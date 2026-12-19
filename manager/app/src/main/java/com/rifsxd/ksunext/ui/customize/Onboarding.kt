package com.rifsxd.ksunext.ui.customize

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import com.rifsxd.ksunext.R
import com.rifsxd.ksunext.ui.component.SwitchItem
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Surface
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.abs

/**
 * AmbaSU10: new-user onboarding. Shown once on first run (no
 * customization profile yet), skippable, re-openable from Settings.
 * Existing users upgrading are detected via their saved customization
 * keys and never nagged.
 *
 * AmbaSU21: iOS-style redesign - hero visual per page, spring pager with
 * parallax, animated page dots, bottom Continue pill, status-bar safe.
 */
object OnboardingState {
    var show by mutableStateOf(false)

    /** True when this looks like a brand-new AmbaSU install. */
    fun isFirstRun(context: Context): Boolean {
        val p = CustomizePrefs.prefs(context)
        if (p.getBoolean(CustomizePrefs.KEY_ONBOARDED, false)) return false
        val hasCustomization = p.all.keys.any { it.startsWith("amba_") && it != CustomizePrefs.KEY_ONBOARDED }
        if (hasCustomization) {
            // Upgrading user: mark onboarded silently, never show the tour.
            p.edit { putBoolean(CustomizePrefs.KEY_ONBOARDED, true) }
            return false
        }
        return true
    }

    fun markDone(context: Context) {
        CustomizePrefs.prefs(context).edit { putBoolean(CustomizePrefs.KEY_ONBOARDED, true) }
        show = false
    }
}

private val OnboardSeeds = listOf(
    Color(0xFF3482FF), // Miuix blue
    Color(0xFFE5484D), // taillight red
    Color(0xFF30A46C),
    Color(0xFFF76B15),
    Color(0xFF8E4EC6),
    Color(0xFF12A594),
)

private const val PAGE_COUNT = 5

@Composable
fun OnboardingOverlay() {
    if (!OnboardingState.show) return
    val context = LocalContext.current
    val scheme = MiuixTheme.colorScheme
    val scope = rememberCoroutineScope()
    val pagerState = rememberPagerState(pageCount = { PAGE_COUNT })
    var wallpaperSet by remember { mutableStateOf(CustomizeRuntime.wallpaperKind != WallpaperKind.NONE) }

    val pickWallpaper = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val kind = importWallpaper(context, uri)
                wallpaperSet = kind != WallpaperKind.NONE
            }
        }
    }

    val page = pagerState.currentPage
    val lastPage = page == PAGE_COUNT - 1

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(scheme.background)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // Skip - subtle, top trailing, clear of the status bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.End
            ) {
                Text(
                    text = stringResource(R.string.ambasu_onboard_skip),
                    fontSize = 15.sp,
                    color = scheme.onBackground.copy(alpha = 0.55f),
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { OnboardingState.markDone(context) }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }

            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) { p ->
                val offset = (pagerState.currentPage - p) + pagerState.currentPageOffsetFraction
                OnboardPage(
                    page = p,
                    offset = offset,
                    settled = pagerState.settledPage == p,
                    wallpaperSet = wallpaperSet,
                    onPickWallpaper = { pickWallpaper.launch(arrayOf("image/*", "video/*")) }
                )
            }

            // Page dots - active dot stretches into a pill with a spring
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp, bottom = 18.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                repeat(PAGE_COUNT) { i ->
                    val active = i == page
                    val dotWidth by animateDpAsState(
                        targetValue = if (active) 22.dp else 8.dp,
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioMediumBouncy,
                            stiffness = Spring.StiffnessMediumLow
                        ),
                        label = "dotWidth"
                    )
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 3.dp)
                            .size(width = dotWidth, height = 8.dp)
                            .clip(CircleShape)
                            .background(
                                if (active) scheme.primary
                                else scheme.onBackground.copy(alpha = 0.22f)
                            )
                    )
                }
            }

            // Continue - full-width pill, spring press feedback
            val interaction = remember { MutableInteractionSource() }
            val pressed by interaction.collectIsPressedAsState()
            val pressScale by animateFloatAsState(
                targetValue = if (pressed) 0.965f else 1f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMedium
                ),
                label = "continueScale"
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .padding(bottom = 20.dp)
                    .graphicsLayer { scaleX = pressScale; scaleY = pressScale }
                    .clip(RoundedCornerShape(50))
                    .background(scheme.primary)
                    .clickable(interactionSource = interaction, indication = null) {
                        if (lastPage) {
                            OnboardingState.markDone(context)
                        } else {
                            scope.launch {
                                pagerState.animateScrollToPage(
                                    page + 1,
                                    animationSpec = spring(
                                        dampingRatio = Spring.DampingRatioNoBouncy,
                                        stiffness = Spring.StiffnessMediumLow
                                    )
                                )
                            }
                        }
                    }
                    .padding(vertical = 16.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(
                        if (lastPage) R.string.ambasu_onboard_finish
                        else R.string.ambasu_onboard_continue
                    ),
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White
                )
            }
        }
    }
}

@Composable
private fun OnboardPage(
    page: Int,
    offset: Float,
    settled: Boolean,
    wallpaperSet: Boolean,
    onPickWallpaper: () -> Unit
) {
    val scheme = MiuixTheme.colorScheme

    // Staggered spring entrances once the page settles
    val heroScale = remember(page) { Animatable(0.82f) }
    val heroAlpha = remember(page) { Animatable(0f) }
    val textRise = remember(page) { Animatable(26f) }
    val textAlpha = remember(page) { Animatable(0f) }
    LaunchedEffect(settled) {
        if (settled) {
            launch {
                heroAlpha.animateTo(1f, spring(stiffness = Spring.StiffnessMediumLow))
            }
            launch {
                heroScale.animateTo(
                    1f,
                    spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow)
                )
            }
            delay(90)
            launch { textAlpha.animateTo(1f, spring(stiffness = Spring.StiffnessMediumLow)) }
            launch {
                textRise.animateTo(
                    0f,
                    spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)
                )
            }
        }
    }

    val parallax = offset * 46f
    val pageAlpha = 1f - 0.35f * abs(offset).coerceIn(0f, 1f)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = pageAlpha }
            .padding(horizontal = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(18.dp))

        Box(
            modifier = Modifier
                .graphicsLayer {
                    translationX = parallax
                    scaleX = heroScale.value
                    scaleY = heroScale.value
                    alpha = heroAlpha.value
                },
            contentAlignment = Alignment.Center
        ) {
            when (page) {
                0 -> WelcomeHero()
                1 -> GlassHero()
                2 -> IconHero(Icons.Filled.Palette)
                3 -> MusicHero()
                else -> IconHero(Icons.Filled.VerifiedUser)
            }
        }

        Spacer(Modifier.height(34.dp))

        Column(
            modifier = Modifier.graphicsLayer {
                translationY = textRise.value
                alpha = textAlpha.value
            },
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = stringResource(
                    when (page) {
                        0 -> R.string.ambasu_onboard_title
                        1 -> R.string.ambasu_onboard_glass_title
                        2 -> R.string.ambasu_onboard_setup_title
                        3 -> R.string.ambasu_onboard_music_title
                        else -> R.string.ambasu_onboard_root_title
                    }
                ),
                fontSize = 29.sp,
                fontWeight = FontWeight.Bold,
                color = scheme.onBackground,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = stringResource(
                    when (page) {
                        0 -> R.string.ambasu_onboard_welcome_sub
                        1 -> R.string.ambasu_onboard_glass_sub
                        2 -> R.string.ambasu_onboard_custom_sub
                        3 -> R.string.ambasu_onboard_music_sub
                        else -> R.string.ambasu_onboard_root_note
                    }
                ),
                fontSize = 16.sp,
                lineHeight = 22.sp,
                color = scheme.onBackground.copy(alpha = 0.62f),
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 6.dp)
            )
        }

        if (page == 2) {
            Spacer(Modifier.height(20.dp))
            SetupControls(
                wallpaperSet = wallpaperSet,
                onPickWallpaper = onPickWallpaper
            )
        }
    }
}

@Composable
private fun WelcomeHero() {
    val scheme = MiuixTheme.colorScheme
    Box(contentAlignment = Alignment.Center) {
        // Soft glow behind the icon
        Box(
            modifier = Modifier
                .size(190.dp)
                .clip(CircleShape)
                .background(
                    Brush.radialGradient(
                        listOf(scheme.primary.copy(alpha = 0.30f), Color.Transparent)
                    )
                )
        )
        Surface(
            modifier = Modifier.size(124.dp),
            color = colorResource(id = R.color.ic_launcher_background),
            shape = RoundedCornerShape(30.dp)
        ) {
            Image(
                painter = painterResource(id = R.drawable.ic_launcher_foreground),
                contentDescription = null,
                modifier = Modifier.scale(1.5f)
            )
        }
    }
}

@Composable
private fun GlassHero() {
    val scheme = MiuixTheme.colorScheme
    Box(
        modifier = Modifier.size(190.dp),
        contentAlignment = Alignment.Center
    ) {
        // Back card, tilted
        Box(
            modifier = Modifier
                .size(width = 150.dp, height = 104.dp)
                .graphicsLayer { rotationZ = -9f; translationX = -16f; translationY = 10f }
                .clip(RoundedCornerShape(22.dp))
                .background(scheme.primary.copy(alpha = 0.16f))
                .border(1.dp, scheme.onBackground.copy(alpha = 0.14f), RoundedCornerShape(22.dp))
        )
        // Front glass card
        Box(
            modifier = Modifier
                .size(width = 158.dp, height = 112.dp)
                .graphicsLayer { rotationZ = 5f; translationX = 12f; translationY = -6f }
                .clip(RoundedCornerShape(22.dp))
                .background(scheme.surfaceContainerHigh.copy(alpha = 0.55f))
                .border(1.dp, scheme.onBackground.copy(alpha = 0.20f), RoundedCornerShape(22.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Filled.Layers,
                contentDescription = null,
                tint = scheme.primary,
                modifier = Modifier.size(46.dp)
            )
        }
    }
}

@Composable
private fun IconHero(icon: ImageVector) {
    val scheme = MiuixTheme.colorScheme
    Box(contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier
                .size(190.dp)
                .clip(CircleShape)
                .background(
                    Brush.radialGradient(
                        listOf(scheme.primary.copy(alpha = 0.26f), Color.Transparent)
                    )
                )
        )
        Box(
            modifier = Modifier
                .size(116.dp)
                .clip(CircleShape)
                .background(
                    Brush.linearGradient(
                        listOf(scheme.primary, scheme.primary.copy(alpha = 0.72f))
                    )
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(54.dp)
            )
        }
    }
}

@Composable
private fun MusicHero() {
    val scheme = MiuixTheme.colorScheme
    // Looping progress shimmer for the mini player
    val progress = remember { Animatable(0.18f) }
    LaunchedEffect(Unit) {
        while (true) {
            progress.animateTo(0.82f, spring(stiffness = 14f))
            delay(500)
            progress.animateTo(0.18f, spring(stiffness = 14f))
            delay(500)
        }
    }
    Box(
        modifier = Modifier
            .size(width = 196.dp, height = 150.dp)
            .clip(RoundedCornerShape(26.dp))
            .background(scheme.surfaceContainerHigh.copy(alpha = 0.6f))
            .border(1.dp, scheme.onBackground.copy(alpha = 0.16f), RoundedCornerShape(26.dp))
            .padding(16.dp)
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(scheme.primary, scheme.primary.copy(alpha = 0.55f))
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Filled.MusicNote,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(26.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column {
                    Box(
                        modifier = Modifier
                            .size(width = 84.dp, height = 10.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(scheme.onBackground.copy(alpha = 0.32f))
                    )
                    Spacer(Modifier.height(7.dp))
                    Box(
                        modifier = Modifier
                            .size(width = 58.dp, height = 8.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(scheme.onBackground.copy(alpha = 0.18f))
                    )
                }
            }
            Spacer(Modifier.height(18.dp))
            // Hairline progress
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(scheme.onBackground.copy(alpha = 0.15f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress.value)
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(scheme.primary)
                )
            }
            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(scheme.primary),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Filled.PlayArrow,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun SetupControls(
    wallpaperSet: Boolean,
    onPickWallpaper: () -> Unit
) {
    val context = LocalContext.current
    val scheme = MiuixTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
    ) {
        Text(
            text = stringResource(R.string.ambasu_onboard_theme),
            fontWeight = FontWeight.SemiBold,
            color = scheme.onBackground
        )
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OnboardSeeds.forEach { color ->
                val selected = CustomizeRuntime.themeSeed == color &&
                    CustomizeRuntime.themeColorMode == ThemeColorMode.CUSTOM
                val dotScale by animateFloatAsState(
                    targetValue = if (selected) 1.14f else 1f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessMedium
                    ),
                    label = "seedScale"
                )
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .graphicsLayer { scaleX = dotScale; scaleY = dotScale }
                        .clip(CircleShape)
                        .background(color)
                        .then(
                            if (selected) Modifier.border(3.dp, scheme.onBackground, CircleShape)
                            else Modifier
                        )
                        .clickable {
                            CustomizeRuntime.themeColorMode = ThemeColorMode.CUSTOM
                            CustomizeRuntime.themeSeed = color
                            CustomizePrefs.prefs(context).edit {
                                putString(CustomizePrefs.KEY_THEME_COLOR_MODE, ThemeColorMode.CUSTOM.name)
                                putInt(CustomizePrefs.KEY_THEME_SEED, color.toArgb())
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    if (selected) {
                        Icon(Icons.Filled.Check, null, tint = Color.White, modifier = Modifier.size(20.dp))
                    }
                }
            }
        }
        Spacer(Modifier.height(14.dp))

        ArrowPreference(
            title = stringResource(R.string.ambasu_onboard_wallpaper),
            summary = stringResource(
                if (wallpaperSet) R.string.ambasu_wallpaper_updated
                else R.string.ambasu_onboard_wallpaper_skip
            ),
            startAction = { Icon(Icons.Filled.Image, null) },
            onClick = onPickWallpaper
        )
        SwitchItem(
            icon = Icons.Filled.Check,
            title = stringResource(R.string.ambasu_onboard_glass),
            summary = stringResource(R.string.ambasu_liquid_glass_summary),
            checked = CustomizeRuntime.liquidGlass
        ) { checked ->
            CustomizeRuntime.liquidGlass = checked
            CustomizePrefs.prefs(context).edit {
                putBoolean(CustomizePrefs.KEY_LIQUID_GLASS, checked)
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.ambasu_onboard_effect),
            fontWeight = FontWeight.SemiBold,
            color = scheme.onBackground
        )
        Spacer(Modifier.height(8.dp))
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            BackgroundEffect.entries.chunked(3).forEach { rowEffects ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    rowEffects.forEach { effect ->
                        val selected = CustomizeRuntime.bgEffect == effect
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    if (selected) scheme.primary.copy(alpha = 0.22f)
                                    else scheme.surfaceContainerHigh.copy(alpha = 0.5f)
                                )
                                .clickable {
                                    CustomizeRuntime.bgEffect = effect
                                    CustomizePrefs.prefs(context).edit {
                                        putString(CustomizePrefs.KEY_BG_EFFECT, effect.name)
                                    }
                                }
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = stringResource(bgEffectLabelRes(effect)),
                                fontSize = 13.sp,
                                color = if (selected) scheme.primary else scheme.onBackground
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}
