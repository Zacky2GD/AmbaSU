package com.rifsxd.ksunext.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.animation.*
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.draw.blur
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SnackbarHost
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import top.yukonga.miuix.kmp.basic.Surface
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.activity.viewModels
import androidx.navigation.NavBackStackEntry
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Velocity
import androidx.lifecycle.lifecycleScope
import kotlin.math.abs
import kotlinx.coroutines.launch
import com.ramcosta.composedestinations.DestinationsNavHost
import com.ramcosta.composedestinations.animations.NavHostAnimatedDestinationStyle
import com.ramcosta.composedestinations.generated.NavGraphs
import com.ramcosta.composedestinations.generated.destinations.HomeScreenDestination
import com.ramcosta.composedestinations.generated.destinations.ExecuteModuleActionScreenDestination
import com.ramcosta.composedestinations.generated.destinations.FlashScreenDestination
import com.ramcosta.composedestinations.generated.destinations.ModuleScreenDestination
import com.ramcosta.composedestinations.generated.destinations.MusicScreenDestination
import com.ramcosta.composedestinations.generated.destinations.NowPlayingScreenDestination
import com.ramcosta.composedestinations.generated.destinations.SuperUserScreenDestination
import com.ramcosta.composedestinations.generated.destinations.SettingScreenDestination
import com.ramcosta.composedestinations.utils.isRouteOnBackStackAsState
import com.ramcosta.composedestinations.utils.rememberDestinationsNavigator
import com.rifsxd.ksunext.Natives
import com.rifsxd.ksunext.R
import com.rifsxd.ksunext.ksuApp
import com.rifsxd.ksunext.ui.screen.BottomBarDestination
import com.rifsxd.ksunext.ui.screen.FlashIt
import com.rifsxd.ksunext.ui.theme.KernelSUTheme
import com.rifsxd.ksunext.ui.customize.MotionBlurGuard
import com.rifsxd.ksunext.ui.customize.MotionBlurSurface
import com.rifsxd.ksunext.ui.customize.motionBlur
import com.rifsxd.ksunext.ui.util.*
import com.rifsxd.ksunext.ui.viewmodel.ModuleViewModel
import com.rifsxd.ksunext.ui.viewmodel.SuperUserViewModel

data class ScrollState(
    val isScrollingDown: MutableState<Boolean>,
    val scrollOffset: MutableState<Float>,
    val previousScrollOffset: MutableState<Float>,
)

val LocalScrollState = compositionLocalOf<ScrollState?> { null }
val LocalNavBarEnabled = compositionLocalOf<State<Boolean>?> { null }

@Composable
fun rememberScrollConnection(
    isScrollingDown: MutableState<Boolean>,
    scrollOffset: MutableState<Float>,
    previousScrollOffset: MutableState<Float>,
    threshold: Float = 50f
): NestedScrollConnection {
    return remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                val delta = available.y
                
                // Update scroll offset
                val newOffset = scrollOffset.value + delta
                scrollOffset.value = newOffset
                
                // Calculate the scroll delta from previous offset
                val scrollDelta = previousScrollOffset.value - newOffset
                
                // Only update direction if scroll delta exceeds threshold
                if (abs(scrollDelta) > threshold) {
                    isScrollingDown.value = scrollDelta > 0
                    previousScrollOffset.value = newOffset
                }
                
                return Offset.Zero
            }
            
            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                // Reset offset tracking after fling
                previousScrollOffset.value = scrollOffset.value
                return super.onPostFling(consumed, available)
            }
        }
    }
}

fun Modifier.horizontalSwipeNavigator(
    currentRoute: String?,
    destinations: List<BottomBarDestination>,
    isRtl: Boolean,
    onNavigate: (Int) -> Unit
): Modifier = pointerInput(currentRoute, isRtl) {

    var totalDrag = 0f

    detectHorizontalDragGestures(
        onDragStart = { totalDrag = 0f },
        onHorizontalDrag = { change, dragAmount ->
            change.consume()
            totalDrag += dragAmount
        },
        onDragEnd = {
            val threshold = 150f

            if (kotlin.math.abs(totalDrag) > threshold) {
                val currentIndex = destinations.indexOfFirst {
                    it.direction.route == currentRoute
                }

                if (currentIndex == -1) return@detectHorizontalDragGestures

                if (if (isRtl) totalDrag > 0 else totalDrag < 0) {  
                    val next = (currentIndex + 1)
                        .coerceAtMost(destinations.lastIndex)
                    if (next != currentIndex) onNavigate(next)
                } else {
                    val prev = (currentIndex - 1)
                        .coerceAtLeast(0)
                    if (prev != currentIndex) onNavigate(prev)
                }
            }
        }
    )
}

fun Modifier.trackScroll(
    isScrollingDown: MutableState<Boolean>,
    scrollOffset: MutableState<Float>,
    previousScrollOffset: MutableState<Float>,
    threshold: Float = 50f
): Modifier {
    val scrollConnection = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            val delta = available.y
            
            // Update scroll offset
            val newOffset = scrollOffset.value + delta
            scrollOffset.value = newOffset
            
            // Calculate the scroll delta from previous offset
            val scrollDelta = previousScrollOffset.value - newOffset
            
            // Only update direction if scroll delta exceeds threshold
            if (abs(scrollDelta) > threshold) {
                isScrollingDown.value = scrollDelta > 0
                previousScrollOffset.value = newOffset
            }
            
            return Offset.Zero
        }
        
        override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
            // Reset offset tracking after fling
            previousScrollOffset.value = scrollOffset.value
            return super.onPostFling(consumed, available)
        }
    }
    
    return this.nestedScroll(scrollConnection)
}

class MainActivity : FragmentActivity() {

    private val appLockState = mutableStateOf(false)

    private var pendingIntent: Intent? = null
    var zipUri by mutableStateOf<ArrayList<Uri>?>(null)
    enum class NavigateLocation { SUPERUSER, MODULES, SETTINGS }
    var navigateLoc by mutableStateOf<NavigateLocation?>(null)
    var moduleActionId by mutableStateOf<String?>(null)
    var amoledModeState = mutableStateOf(false)
    var navBarEnabled = mutableStateOf(true)
    private val handler = Handler(Looper.getMainLooper())

    val moduleViewModel: ModuleViewModel by viewModels()
    val superUserViewModel: SuperUserViewModel by viewModels()

    override fun attachBaseContext(newBase: Context?) {
        super.attachBaseContext(newBase?.let { LocaleHelper.applyLanguage(it) })
    }

    override fun onCreate(savedInstanceState: Bundle?) {

        super.onCreate(savedInstanceState)

        lifecycleScope.launch {
            if (superUserViewModel.appList.isEmpty()) {
                superUserViewModel.fetchAppList()
            }
            if (moduleViewModel.moduleList.isEmpty()) {
                moduleViewModel.fetchModuleList()
            }
        }

        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }

        try {
            val prefsInit = getSharedPreferences("settings", MODE_PRIVATE)
            amoledModeState.value = prefsInit.getBoolean("enable_amoled", false)
            navBarEnabled.value = prefsInit.getBoolean("enable_navbar", true)
        } catch (_: Exception) {}

        val isManager = Natives.isManager
        // AmbaSU10: hash-gated daemon refresh (replaces the old
        // isManager-only install() call so a stale or broken
        // /data/adb/ksud can repair itself whenever root is reachable).
        lifecycleScope.launch {
            com.rifsxd.ksunext.ui.util.refreshDaemonIfNeeded(isManager)
        }

        if ((intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0) {
            intent.extras?.clear()
            intent = null
        }

        val prefsInit = getSharedPreferences("settings", MODE_PRIVATE)
        val enableStartupAnimation = prefsInit.getBoolean("enable_startup_animation", true)
        // AmbaSU10: locked when a PIN is set or the legacy biometric lock is on.
        val requireBiometric = prefsInit.getBoolean("enable_biometric_lock", false) ||
            com.rifsxd.ksunext.ui.customize.PinLockManager.isPinSet(this)

        if (savedInstanceState != null) {
            appLockState.value = savedInstanceState.getBoolean("appLockState", requireBiometric)
        } else {
            appLockState.value = requireBiometric
        }

        // AmbaSU10: first-run welcome tour (existing users auto-skip).
        if (com.rifsxd.ksunext.ui.customize.OnboardingState.isFirstRun(this)) {
            com.rifsxd.ksunext.ui.customize.OnboardingState.show = true
        }

        if(intent != null)
            handleIntent(intent)

        com.rifsxd.ksunext.ui.customize.CustomizeRuntime.init(this)
        com.rifsxd.ksunext.ui.customize.MusicPlayer.init(this)

        setContent { Box(modifier = Modifier.fillMaxSize()) {
            KernelSUTheme(amoledMode = amoledModeState.value) {
                // AmbaSU: custom wallpaper behind everything + custom app name
                val ambaWallpaperActive =
                    com.rifsxd.ksunext.ui.customize.CustomizeRuntime.wallpaperKind !=
                        com.rifsxd.ksunext.ui.customize.WallpaperKind.NONE
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            if (ambaWallpaperActive) {
                                if (androidx.compose.foundation.isSystemInDarkTheme()) Color.Black else Color(0xFFF7F7F7)
                            } else {
                                MiuixTheme.colorScheme.background
                            }
                        )
                ) {
                    // Wallpaper itself is drawn inside the layerBackdrop box below
                    // so the glass navigation bar blurs it too.
                }
                CompositionLocalProvider(
                    com.rifsxd.ksunext.ui.customize.LocalCustomAppName provides
                        com.rifsxd.ksunext.ui.customize.CustomizeRuntime.displayName()
                ) {
                var showSplash by remember { mutableStateOf(enableStartupAnimation) }
                var splashRotationTarget by remember { mutableStateOf(0f) }
                val splashRotation by animateFloatAsState(
                    targetValue = splashRotationTarget,
                    animationSpec = tween(
                        durationMillis = 1400,
                        easing = FastOutSlowInEasing
                    ),
                    finishedListener = {
                        showSplash = false
                    },
                    label = "splashRotation"
                )

                LaunchedEffect(appLockState.value) {
                    if (!appLockState.value && showSplash) {
                        splashRotationTarget += 360f * 6
                    }
                }

                AnimatedContent(
                    targetState = showSplash,
                    transitionSpec = {
                        // AmbaSU23: smooth HyperOS splash handoff (fade+scale).
                        (fadeIn(animationSpec = tween(220)) + androidx.compose.animation.scaleIn(initialScale = 0.98f, animationSpec = tween(220))) togetherWith
                            (fadeOut(animationSpec = tween(220)) + androidx.compose.animation.scaleOut(targetScale = 1.02f, animationSpec = tween(220)))
                    },
                    label = "appSplashTransition"
                ) { isSplashVisible ->
                    if (isSplashVisible) {
                        // AmbaSU23 HyperOS loading screen: wallpaper-aware
                        // backdrop, tonal app-icon card, big title and the
                        // HyperOS loading indicator (custom media replaces
                        // the icon art; the rotation timer still drives
                        // when the splash ends).
                        Box(
                            modifier = Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background),
                            contentAlignment = Alignment.Center
                        ) {
                            com.rifsxd.ksunext.ui.customize.WallpaperBackground(modifier = Modifier.fillMaxSize())
                            Box(
                                modifier = Modifier.fillMaxSize().background(
                                    MiuixTheme.colorScheme.background.copy(alpha = 0.35f)
                                )
                            )
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                val customLoading =
                                    com.rifsxd.ksunext.ui.customize.CustomizeRuntime.loadingKind !=
                                        com.rifsxd.ksunext.ui.customize.LoadingKind.ORIGINAL &&
                                        com.rifsxd.ksunext.ui.customize.LoadingIconStore
                                            .currentFile(this@MainActivity) != null
                                if (customLoading) {
                                    com.rifsxd.ksunext.ui.customize.AmbaLoadingIndicator(size = 160.dp)
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .size(104.dp)
                                            .clip(androidx.compose.foundation.shape.RoundedCornerShape(30.dp))
                                            .background(MiuixTheme.colorScheme.primaryContainer.copy(alpha = 0.55f))
                                            .border(
                                                0.5.dp,
                                                MiuixTheme.colorScheme.primary.copy(alpha = 0.25f),
                                                androidx.compose.foundation.shape.RoundedCornerShape(30.dp)
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            painter = painterResource(R.drawable.ic_ksu_next),
                                            contentDescription = null,
                                            tint = MiuixTheme.colorScheme.primary,
                                            modifier = Modifier
                                                .size(64.dp)
                                                .graphicsLayer { rotationZ = splashRotation }
                                        )
                                    }
                                }
                                Spacer(Modifier.height(22.dp))
                                Text(
                                    text = com.rifsxd.ksunext.ui.customize.CustomizeRuntime.displayName(),
                                    fontSize = 30.sp,
                                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                                    color = MiuixTheme.colorScheme.onBackground
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = stringResource(R.string.ambasu_splash_tagline),
                                    fontSize = 14.sp,
                                    color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.62f)
                                )
                                Spacer(Modifier.height(26.dp))
                                if (!customLoading) {
                                    com.rifsxd.ksunext.ui.customize.HyperOsLoadingIndicator(size = 52.dp)
                                }
                            }
                        }
                    } else {
                        val navController = rememberNavController()
                        val snackBarHostState = remember { SnackbarHostState() }
                        val currentDestination = navController.currentBackStackEntryAsState().value?.destination
                        val bottomBarRoutes = remember {
                            BottomBarDestination.entries.map { it.direction.route }.toSet()
                        }
                        val navigator = navController.rememberDestinationsNavigator()

                        val isManager = Natives.isManager
                        val fullFeatured = Natives.isFullFeatured()

                        val currentBackStackEntry by navController.currentBackStackEntryAsState()
                        val currentRoute = currentBackStackEntry?.destination?.route

                        val homeDestination = BottomBarDestination.entries.firstOrNull()
                        val startRoute = homeDestination?.direction?.route

                        if (homeDestination != null && startRoute != null) {
                            BackHandler(enabled = currentRoute != startRoute && currentRoute in bottomBarRoutes) {
                                navigator.navigate(homeDestination.direction) {
                                    popUpTo(NavGraphs.root) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            }
                        }

                        // Track the last bottom bar destination index for directional animations
                        var lastBottomBarIndex by remember { mutableStateOf(0) }
                        var isBottomBarNavigation by remember { mutableStateOf(false) }

                        // Scroll state for bottom bar visibility
                        val isScrollingDown = remember { mutableStateOf(false) }
                        val scrollOffset = remember { mutableStateOf(0f) }
                        val previousScrollOffset = remember { mutableStateOf(0f) }

                        // Remember the last valid navbar selection (persists across navbar hide/show)
                        val lastValidNavbarSelection = remember { mutableStateOf(0) }

                        LaunchedEffect(zipUri, navigateLoc, moduleActionId) {
                            if (moduleActionId != null) {
                                navigator.navigate(ExecuteModuleActionScreenDestination(moduleActionId!!))
                                moduleActionId = null
                            }

                            if (!zipUri.isNullOrEmpty()) {
                                val uris = zipUri!!
                                val component = intent?.component?.className
                                val flashIt = when {
                                    // explicit legacy entry point
                                    component?.endsWith("FlashAnyKernel") == true -> FlashIt.FlashAnyKernel(uris.first())
                                    // auto-detect: single AnyKernel3 zip flashes as kernel, anything else as module(s)
                                    uris.size == 1 && ZipUtils.isAnyKernel3Zip(applicationContext, uris.first()) ->
                                        FlashIt.FlashAnyKernel(uris.first())
                                    else -> FlashIt.FlashModules(uris)
                                }

                                navigator.navigate(
                                    FlashScreenDestination(flashIt = flashIt)
                                )
                                zipUri = null
                            }

                            if (zipUri.isNullOrEmpty() && navigateLoc != null) {
                                when (navigateLoc) {
                                    NavigateLocation.SUPERUSER -> { com.rifsxd.ksunext.ui.screen.UtilitiesState.requestedTab = 1; navigator.navigate(com.ramcosta.composedestinations.generated.destinations.UtilitiesScreenDestination) {
                                        popUpTo(NavGraphs.root.startRoute) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    } }
                                    NavigateLocation.MODULES -> { com.rifsxd.ksunext.ui.screen.UtilitiesState.requestedTab = 0; navigator.navigate(com.ramcosta.composedestinations.generated.destinations.UtilitiesScreenDestination) {
                                        popUpTo(NavGraphs.root.startRoute) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    } }
                                    NavigateLocation.SETTINGS -> navigator.navigate(SettingScreenDestination) {
                                        popUpTo(NavGraphs.root.startRoute) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                    else -> { /* no-op for exhaustiveness */ }
                                }
                                navigateLoc = null
                            }
                        }

                        // AmbaSU39: bottom nav hidden while the
                        // Terminal segment is open (Termux-style
                        // fullscreen); swipe up from the bottom
                        // edge reveals it, auto-hide after 3s.
                        val terminalActive =
                            com.rifsxd.ksunext.ui.screen.UtilitiesState.terminalActive
                        val navRevealed =
                            com.rifsxd.ksunext.ui.screen.UtilitiesState.navRevealed
                        LaunchedEffect(terminalActive, navRevealed) {
                            if (terminalActive && navRevealed) {
                                kotlinx.coroutines.delay(3000)
                                com.rifsxd.ksunext.ui.screen.UtilitiesState.navRevealed = false
                            }
                        }
                        val showBottomBar = when (currentDestination?.route) {
                            FlashScreenDestination.route -> false // Hide for FlashScreenDestination
                            ExecuteModuleActionScreenDestination.route -> false // Hide for ExecuteModuleActionScreen
                            NowPlayingScreenDestination.route -> false // AmbaSU13: fullscreen player owns the screen
                            else -> !isScrollingDown.value && navBarEnabled.value &&
                                (!terminalActive || navRevealed)
                        }

                        val backdrop = rememberLayerBackdrop()
                        Scaffold(
                            contentWindowInsets = WindowInsets(0, 0, 0, 0),
                            snackbarHost = { SnackbarHost(snackBarHostState) }
                        ) { innerPadding ->
                            // AmbaSU fix: provide snackbar/scroll/nav locals to the
                            // WHOLE scaffold content (backdrop box + overlay + sheets).
                            // Previously they only wrapped the NavHost, so opening the
                            // music sheet from the nav overlay crashed on
                            // LocalSnackbarHost (its default throws).
                            CompositionLocalProvider(
                                LocalSnackbarHost provides snackBarHostState,
                                LocalScrollState provides ScrollState(
                                    isScrollingDown = isScrollingDown,
                                    scrollOffset = scrollOffset,
                                    previousScrollOffset = previousScrollOffset,
                                ),
                                LocalNavBarEnabled provides navBarEnabled,
                                // AmbaSU4: popup surfaces (sheets/dialogs/menus)
                                // sample this backdrop for true glass blur.
                                com.rifsxd.ksunext.ui.customize.LocalAmbaBackdrop provides backdrop
                            ) {
                            // AmbaSU32: frame-time guard sampler for motion blur.
                            com.rifsxd.ksunext.ui.customize.MotionBlurFrameMonitor()
                            Box(modifier = Modifier.fillMaxSize()) {
                            // Backdrop recording wraps only the content (wallpaper +
                            // screens). The glass bar/strip stay OUTSIDE it, per
                            // Miuix guidance, so their backdrop blur samples the
                            // content behind them instead of themselves.
                            Box(modifier = Modifier.fillMaxSize().layerBackdrop(backdrop)) {
                                // AmbaSU wallpaper inside the backdrop layer so the
                                // glass bottom bar gets a true backdrop blur over it.
                                com.rifsxd.ksunext.ui.customize.WallpaperBackground(modifier = Modifier.fillMaxSize())
                                com.rifsxd.ksunext.ui.customize.AccentGlowOverlay(modifier = Modifier.fillMaxSize())
                                // AmbaSU6: animated background effects, inside the
                                // backdrop recording box so glass surfaces blur
                                // them too; below screen content, touch-transparent.
                                com.rifsxd.ksunext.ui.customize.BackgroundEffectOverlay(modifier = Modifier.fillMaxSize())
                                CompositionLocalProvider(
                                    LocalSnackbarHost provides snackBarHostState,
                                    LocalScrollState provides ScrollState(
                                        isScrollingDown = isScrollingDown,
                                        scrollOffset = scrollOffset,
                                        previousScrollOffset = previousScrollOffset,
                                    ),
                                    LocalNavBarEnabled provides navBarEnabled
                                ) {
                                    val visibleDestinations = remember(fullFeatured) {
                                        BottomBarDestination.entries.filter { fullFeatured || !it.rootRequired }
                                    }

                                    fun navigateToIndex(index: Int) {
                                        val destination = visibleDestinations.getOrNull(index) ?: return
                                        if (destination.direction.route == currentRoute) return

                                        navigator.navigate(destination.direction) {
                                            popUpTo(NavGraphs.root.startRoute) {
                                                saveState = true
                                            }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    }

                                    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
                                    val isRtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
                                    val animationDirection = if (isRtl) -1 else 1

                                    // AmbaSU27: animated blur for the BLUR
                                    // transition style. The blur radius
                                    // tweens 14dp -> 0 on every route
                                    // change (spring), layered over the
                                    // fade + scale below, so screens
                                    // cross-blur instead of popping. At
                                    // rest the radius is 0, so the
                                    // backdrop recording box is never
                                    // sampled through a standing blur
                                    // (v25's host-blur suspect stays
                                    // avoided: radius only exists
                                    // mid-transition).
                                    val blurStyleActive =
                                        com.rifsxd.ksunext.ui.customize.CustomizeRuntime.transitionStyle ==
                                            com.rifsxd.ksunext.ui.customize.TransitionStyle.BLUR
                                    val hostBlur = remember {
                                        androidx.compose.animation.core.Animatable(0f)
                                    }
                                    LaunchedEffect(currentRoute, blurStyleActive) {
                                        if (blurStyleActive) {
                                            hostBlur.snapTo(14f)
                                            hostBlur.animateTo(
                                                0f,
                                                androidx.compose.animation.core.spring(
                                                    dampingRatio = 0.9f,
                                                    stiffness = 260f
                                                )
                                            )
                                        } else {
                                            hostBlur.snapTo(0f)
                                        }
                                    }
                                    // AmbaSU33 motion blur EFFECT: whole
                                    // content smears along global motion
                                    // velocity (scroll/fling/pan/page
                                    // swipe), peaks mid-motion, settles
                                    // crisp at rest. Proper on/off,
                                    // default OFF: when disabled no
                                    // observers, no layer, no shader.
                                    val mbSettings =
                                        com.rifsxd.ksunext.ui.customize.CustomizeRuntime.motionBlur
                                    val mbScope = rememberCoroutineScope()
                                    // AmbaSU36: plain snapshot state,
                                    // NOT Animatable. v33-v35 stored
                                    // velocity in Animatable and set
                                    // it via snapTo() inside a job
                                    // that every new scroll event
                                    // cancelled; snapTo queues on
                                    // the Animatable mutator lock
                                    // (held by the decay animateTo),
                                    // so during continuous scroll
                                    // each snap was cancelled before
                                    // it landed and velocity stayed
                                    // ~0 mid-scroll = no blur on
                                    // device despite correct math.
                                    // Plain state sets synchronously
                                    // in the scroll callback itself.
                                    var mbVelX by remember {
                                        mutableFloatStateOf(0f)
                                    }
                                    var mbVelY by remember {
                                        mutableFloatStateOf(0f)
                                    }
                                    val mbDensity =
                                        androidx.compose.ui.platform
                                            .LocalDensity.current.density
                                    var mbVelJob by remember {
                                        mutableStateOf<kotlinx.coroutines.Job?>(null)
                                    }
                                    // AmbaSU35 anti-flicker hysteresis:
                                    // engage at full threshold, stay
                                    // engaged until motion settles, so
                                    // velocity hovering at the threshold
                                    // cannot chatter the effect on/off.
                                    val mbHysteresis = remember {
                                        com.rifsxd.ksunext.ui.customize
                                            .MotionBlurHysteresis()
                                    }
                                    var mbEngaged by remember { mutableStateOf(false) }
                                    fun pushMotionVelocity(
                                        vx: Float, vy: Float, source: String,
                                    ) {
                                        val speed = kotlin.math.hypot(vx, vy)
                                        val engagedNow = mbHysteresis.update(
                                            speed,
                                            com.rifsxd.ksunext.ui.customize
                                                .motionBlurThresholdPx(
                                                    mbSettings.sensitivity
                                                ),
                                        )
                                        // AmbaSU36 debug proof: raw
                                        // velocity recorded even below
                                        // threshold, trail computed
                                        // with the same math + density
                                        // scale the layer uses.
                                        if (mbSettings.debugReadout) {
                                            val (tx, ty) =
                                                com.rifsxd.ksunext.ui.customize
                                                    .motionBlurScreenVector(
                                                        settings = mbSettings,
                                                        velocityX = vx,
                                                        velocityY = vy,
                                                        frameScale =
                                                            MotionBlurGuard.frameScale,
                                                        lowRamScale =
                                                            MotionBlurGuard.lowRamScale,
                                                        thresholdScale =
                                                            if (engagedNow) 0.55f else 1f,
                                                        densityScale =
                                                            com.rifsxd.ksunext.ui.customize
                                                                .motionBlurDensityScale(mbDensity),
                                                    )
                                            com.rifsxd.ksunext.ui.customize
                                                .MotionBlurDebug.update(
                                                    vx, vy,
                                                    kotlin.math.hypot(tx, ty),
                                                    source, engagedNow,
                                                )
                                        }
                                        if (!engagedNow) return
                                        if (!mbEngaged) mbEngaged = true
                                        // Synchronous set: velocity is
                                        // live this frame, no coroutine
                                        // or mutator lock in between.
                                        mbVelX = vx
                                        mbVelY = vy
                                        mbVelJob?.cancel()
                                        mbVelJob = mbScope.launch {
                                            // Hold full velocity while
                                            // motion continues (each
                                            // scroll event restarts
                                            // this job); decay only
                                            // after motion stops, so
                                            // trails stay at full
                                            // length mid-scroll.
                                            kotlinx.coroutines.delay(110)
                                            val settle = com.rifsxd.ksunext.ui.customize
                                                .motionBlurSettleMs(mbSettings.shutter)
                                            val startX = mbVelX
                                            val startY = mbVelY
                                            var startMs = -1L
                                            while (true) {
                                                var done = false
                                                androidx.compose.runtime
                                                    .withFrameMillis { frame ->
                                                        if (startMs < 0L) startMs = frame
                                                        val t = ((frame - startMs)
                                                            .toFloat() / settle)
                                                            .coerceIn(0f, 1f)
                                                        val eased = 1f -
                                                            FastOutSlowInEasing
                                                                .transform(t)
                                                        mbVelX = startX * eased
                                                        mbVelY = startY * eased
                                                        done = t >= 1f
                                                    }
                                                if (done) break
                                            }
                                            mbVelX = 0f
                                            mbVelY = 0f
                                            // Settled at rest: disengage.
                                            // Vector is already identity,
                                            // so this cannot pop/flicker.
                                            mbHysteresis.reset()
                                            mbEngaged = false
                                        }
                                    }
                                    // Page swipe / route change = camera turn.
                                    var mbPrevRoute by remember { mutableStateOf<String?>(null) }
                                    LaunchedEffect(currentRoute) {
                                        val prev = mbPrevRoute
                                        if (prev != null && prev != currentRoute &&
                                            mbSettings.enabled && mbSettings.transitions
                                        ) {
                                            val targetIdx = BottomBarDestination.entries
                                                .indexOfFirst { it.direction.route == currentRoute }
                                            val prevIdx = BottomBarDestination.entries
                                                .indexOfFirst { it.direction.route == prev }
                                            val sign = when {
                                                targetIdx != -1 && prevIdx != -1 ->
                                                    (if (targetIdx > prevIdx) 1f else -1f) *
                                                        animationDirection
                                                currentRoute in bottomBarRoutes &&
                                                    prev !in bottomBarRoutes ->
                                                    -animationDirection.toFloat()
                                                else -> animationDirection.toFloat()
                                            }
                                            // AmbaSU38 tab-switch fix: clear stale
                                            // scroll velocity from previous tab first
                                            // (smeared stuck frame), then gentle streak.
                                            mbVelJob?.cancel()
                                            mbVelX = 0f; mbVelY = 0f
                                            mbHysteresis.reset(); mbEngaged = false
                                            pushMotionVelocity(sign * 800f, 0f, "route")
                                        }
                                        mbPrevRoute = currentRoute
                                    }
                                    // AmbaSU37 test pulse: toggle-on /
                                    // Test blur injects a synthetic
                                    // fast pan so activation streaks
                                    // the screen once, undeniably.
                                    val mbPulse =
                                        com.rifsxd.ksunext.ui.customize.MotionBlurPulse.trigger
                                    LaunchedEffect(mbPulse) {
                                        if (mbPulse > 0 && mbSettings.enabled) {
                                            pushMotionVelocity(1700f, 450f, "test")
                                        }
                                    }
                                    val mbScrollConnection = remember(
                                        mbSettings.enabled, mbSettings.scroll,
                                        mbSettings.sensitivity,
                                        mbSettings.debugReadout,
                                        mbSettings.intensity,
                                        mbSettings.shutter,
                                    ) {
                                        object : NestedScrollConnection {
                                            private var lastNs = 0L
                                            override fun onPostScroll(
                                                consumed: Offset,
                                                available: Offset,
                                                source: NestedScrollSource,
                                            ): Offset {
                                                val now = System.nanoTime()
                                                if (lastNs != 0L &&
                                                    (consumed.x != 0f || consumed.y != 0f)
                                                ) {
                                                    val dtMs = ((now - lastNs) / 1_000_000f)
                                                        .coerceIn(4f, 50f)
                                                    pushMotionVelocity(
                                                        consumed.x / dtMs * 1000f,
                                                        consumed.y / dtMs * 1000f,
                                                        "scroll",
                                                    )
                                                }
                                                lastNs = now
                                                return Offset.Zero
                                            }
                                            override suspend fun onPreFling(
                                                available: Velocity,
                                            ): Velocity {
                                                pushMotionVelocity(
                                                    available.x, available.y, "prefling",
                                                )
                                                return Velocity.Zero
                                            }
                                            // AmbaSU36: fling velocity
                                            // AFTER the list consumes it
                                            // too (some lists swallow
                                            // pre-fling); consumed is
                                            // what actually moved.
                                            override suspend fun onPostFling(
                                                consumed: Velocity,
                                                available: Velocity,
                                            ): Velocity {
                                                pushMotionVelocity(
                                                    consumed.x, consumed.y, "postfling",
                                                )
                                                return Velocity.Zero
                                            }
                                        }
                                    }

                                    val hostModifier = Modifier
                                        .padding(innerPadding)
                                        .fillMaxSize()
                                        .then(
                                            if (mbSettings.enabled && mbSettings.scroll) {
                                                Modifier
                                                    .nestedScroll(mbScrollConnection)
                                                    .pointerInput(mbSettings.enabled) {
                                                        // Observe pan velocity
                                                        // without consuming:
                                                        // Initial pass only.
                                                        awaitPointerEventScope {
                                                            var lastPos: Offset? = null
                                                            var lastTime = 0L
                                                            var emaX = 0f
                                                            var emaY = 0f
                                                            while (true) {
                                                                val event = awaitPointerEvent(
                                                                    androidx.compose.ui.input.pointer
                                                                        .PointerEventPass.Initial,
                                                                )
                                                                val change = event.changes
                                                                    .firstOrNull { it.pressed }
                                                                if (change == null) {
                                                                    lastPos = null
                                                                    emaX = 0f
                                                                    emaY = 0f
                                                                } else {
                                                                    val pos = change.position
                                                                    val t = change.uptimeMillis
                                                                    val prev = lastPos
                                                                    if (prev != null && t > lastTime) {
                                                                        val dt = (t - lastTime)
                                                                            .coerceIn(4L, 50L)
                                                                        val vx = (pos.x - prev.x) /
                                                                            dt * 1000f
                                                                        val vy = (pos.y - prev.y) /
                                                                            dt * 1000f
                                                                        emaX = emaX * 0.45f + vx * 0.55f
                                                                        emaY = emaY * 0.45f + vy * 0.55f
                                                                        pushMotionVelocity(-emaX, -emaY, "pointer")
                                                                    }
                                                                    lastPos = pos
                                                                    lastTime = t
                                                                }
                                                            }
                                                        }
                                                    }
                                            } else {
                                                Modifier
                                            }
                                        )
                                        .motionBlur(MotionBlurSurface.SCROLL, edge = true) {
                                            com.rifsxd.ksunext.ui.customize
                                                .motionBlurScreenVector(
                                                    settings = mbSettings,
                                                    velocityX = mbVelX,
                                                    velocityY = mbVelY,
                                                    frameScale = MotionBlurGuard.frameScale,
                                                    lowRamScale = MotionBlurGuard.lowRamScale,
                                                    thresholdScale =
                                                        if (mbEngaged) 0.55f else 1f,
                                                    densityScale =
                                                        com.rifsxd.ksunext.ui.customize
                                                            .motionBlurDensityScale(mbDensity),
                                                )
                                        }
                                        .then(
                                            if (blurStyleActive) {
                                                // AmbaSU35: stable layer,
                                                // radius read inside the
                                                // layer block (no per-frame
                                                // recomposition, no modifier
                                                // chain change at zero -
                                                // both flickered content).
                                                // Min radius is visually
                                                // identity; effect never
                                                // detaches while style active.
                                                Modifier.graphicsLayer {
                                                    val radiusPx = hostBlur.value *
                                                        density
                                                    renderEffect =
                                                        androidx.compose.ui.graphics
                                                            .BlurEffect(
                                                                radiusPx.coerceAtLeast(0.1f),
                                                                radiusPx.coerceAtLeast(0.1f),
                                                                androidx.compose.ui.graphics
                                                                    .TileMode.Clamp,
                                                            )
                                                }
                                            } else {
                                                Modifier
                                            }
                                        )
                                        .horizontalSwipeNavigator(
                                            currentRoute = currentRoute,
                                            destinations = visibleDestinations,
                                            isRtl = isRtl,
                                            onNavigate = {
                                                haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.GestureEnd)
                                                navigateToIndex(it)
                                            }
                                        )

                                    DestinationsNavHost(
                                        modifier = hostModifier,
                                        navGraph = NavGraphs.root,
                                        navController = navController,
                                        defaultTransitions = object : NavHostAnimatedDestinationStyle() {
                                            // AmbaSU4 transition customization: style + speed
                                            // come from Customization > Transitions.
                                            private val transStyle = com.rifsxd.ksunext.ui.customize.CustomizeRuntime.transitionStyle
                                            private val transMs = com.rifsxd.ksunext.ui.customize.transitionDurationMs()
                                            private val easing = androidx.compose.animation.core.FastOutSlowInEasing

                                            private fun dirSign(scope: AnimatedContentTransitionScope<NavBackStackEntry>, pop: Boolean): Int {
                                                val targetRoute = scope.targetState.destination.route
                                                val initialRoute = scope.initialState.destination.route
                                                val targetIndex = BottomBarDestination.entries.indexOfFirst { it.direction.route == targetRoute }
                                                val initialIndex = BottomBarDestination.entries.indexOfFirst { it.direction.route == initialRoute }
                                                return when {
                                                    targetIndex != -1 && initialIndex != -1 ->
                                                        (if (targetIndex > initialIndex) 1 else -1) * animationDirection
                                                    pop -> -animationDirection
                                                    targetRoute in bottomBarRoutes && initialRoute !in bottomBarRoutes -> -animationDirection
                                                    else -> animationDirection
                                                }
                                            }

                                            override val enterTransition: AnimatedContentTransitionScope<NavBackStackEntry>.() -> EnterTransition = {
                                                val sign = dirSign(this, pop = false)
                                                when (transStyle) {
                                                    com.rifsxd.ksunext.ui.customize.TransitionStyle.SLIDE ->
                                                        slideInHorizontally(initialOffsetX = { it * sign }, animationSpec = tween(transMs, easing = easing))
                                                    com.rifsxd.ksunext.ui.customize.TransitionStyle.FADE ->
                                                        fadeIn(animationSpec = tween(transMs, easing = easing))
                                                    com.rifsxd.ksunext.ui.customize.TransitionStyle.SCALE ->
                                                        scaleIn(initialScale = 0.92f, animationSpec = tween(transMs, easing = easing)) +
                                                            fadeIn(animationSpec = tween(transMs, easing = easing))
                                                    com.rifsxd.ksunext.ui.customize.TransitionStyle.SHARED_AXIS ->
                                                        slideInHorizontally(initialOffsetX = { it / 3 * sign }, animationSpec = tween(transMs, easing = easing)) +
                                                            fadeIn(animationSpec = tween(transMs, easing = easing))
                                                    com.rifsxd.ksunext.ui.customize.TransitionStyle.BLUR ->
                                                        fadeIn(animationSpec = tween(transMs, easing = easing)) +
                                                            scaleIn(initialScale = 0.97f, animationSpec = tween(transMs, easing = easing))
                                                }
                                            }

                                            override val exitTransition: AnimatedContentTransitionScope<NavBackStackEntry>.() -> ExitTransition = {
                                                val sign = -dirSign(this, pop = false)
                                                when (transStyle) {
                                                    com.rifsxd.ksunext.ui.customize.TransitionStyle.SLIDE ->
                                                        slideOutHorizontally(targetOffsetX = { it * sign }, animationSpec = tween(transMs, easing = easing))
                                                    com.rifsxd.ksunext.ui.customize.TransitionStyle.FADE ->
                                                        fadeOut(animationSpec = tween(transMs, easing = easing))
                                                    com.rifsxd.ksunext.ui.customize.TransitionStyle.SCALE ->
                                                        scaleOut(targetScale = 0.92f, animationSpec = tween(transMs, easing = easing)) +
                                                            fadeOut(animationSpec = tween(transMs, easing = easing))
                                                    com.rifsxd.ksunext.ui.customize.TransitionStyle.SHARED_AXIS ->
                                                        slideOutHorizontally(targetOffsetX = { it / 3 * sign }, animationSpec = tween(transMs, easing = easing)) +
                                                            fadeOut(animationSpec = tween(transMs, easing = easing))
                                                    com.rifsxd.ksunext.ui.customize.TransitionStyle.BLUR ->
                                                        fadeOut(animationSpec = tween(transMs, easing = easing)) +
                                                            scaleOut(targetScale = 0.97f, animationSpec = tween(transMs, easing = easing))
                                                }
                                            }

                                            override val popEnterTransition: AnimatedContentTransitionScope<NavBackStackEntry>.() -> EnterTransition = {
                                                val sign = dirSign(this, pop = true)
                                                when (transStyle) {
                                                    com.rifsxd.ksunext.ui.customize.TransitionStyle.SLIDE ->
                                                        slideInHorizontally(initialOffsetX = { it * sign }, animationSpec = tween(transMs, easing = easing))
                                                    com.rifsxd.ksunext.ui.customize.TransitionStyle.FADE ->
                                                        fadeIn(animationSpec = tween(transMs, easing = easing))
                                                    com.rifsxd.ksunext.ui.customize.TransitionStyle.SCALE ->
                                                        scaleIn(initialScale = 0.92f, animationSpec = tween(transMs, easing = easing)) +
                                                            fadeIn(animationSpec = tween(transMs, easing = easing))
                                                    com.rifsxd.ksunext.ui.customize.TransitionStyle.SHARED_AXIS ->
                                                        slideInHorizontally(initialOffsetX = { it / 3 * sign }, animationSpec = tween(transMs, easing = easing)) +
                                                            fadeIn(animationSpec = tween(transMs, easing = easing))
                                                    com.rifsxd.ksunext.ui.customize.TransitionStyle.BLUR ->
                                                        fadeIn(animationSpec = tween(transMs, easing = easing)) +
                                                            scaleIn(initialScale = 0.97f, animationSpec = tween(transMs, easing = easing))
                                                }
                                            }

                                            override val popExitTransition: AnimatedContentTransitionScope<NavBackStackEntry>.() -> ExitTransition = {
                                                val sign = -dirSign(this, pop = true)
                                                when (transStyle) {
                                                    com.rifsxd.ksunext.ui.customize.TransitionStyle.SLIDE ->
                                                        slideOutHorizontally(targetOffsetX = { it * sign }, animationSpec = tween(transMs, easing = easing))
                                                    com.rifsxd.ksunext.ui.customize.TransitionStyle.FADE ->
                                                        fadeOut(animationSpec = tween(transMs, easing = easing))
                                                    com.rifsxd.ksunext.ui.customize.TransitionStyle.SCALE ->
                                                        scaleOut(targetScale = 0.92f, animationSpec = tween(transMs, easing = easing)) +
                                                            fadeOut(animationSpec = tween(transMs, easing = easing))
                                                    com.rifsxd.ksunext.ui.customize.TransitionStyle.SHARED_AXIS ->
                                                        slideOutHorizontally(targetOffsetX = { it / 3 * sign }, animationSpec = tween(transMs, easing = easing)) +
                                                            fadeOut(animationSpec = tween(transMs, easing = easing))
                                                    com.rifsxd.ksunext.ui.customize.TransitionStyle.BLUR ->
                                                        fadeOut(animationSpec = tween(transMs, easing = easing)) +
                                                            scaleOut(targetScale = 0.97f, animationSpec = tween(transMs, easing = easing))
                                                }
                                            }
                                        }
                                    )
                                }
                            } // backdrop recording box

                                // AmbaSU27: popup scrim composed BELOW
                                // the nav bar. It used to sit above
                                // the bar, so opening any menu
                                // blurred the nav + mini-player out
                                // of existence (vid 2). The popup
                                // overlay host renders above
                                // everything regardless, so menus
                                // stay on top while the bar stays
                                // sharp over the animated blur.
                                com.rifsxd.ksunext.ui.customize.AmbaPopupScrim()

                                // AmbaSU36: motion blur debug readout
                                // pill (only when enabled in adjuster;
                                // outside the blurred host so the
                                // numbers stay sharp in screenshots).
                                com.rifsxd.ksunext.ui.customize
                                    .MotionBlurDebugOverlay()

                                // AmbaSU10: single merged glass bar — the
                                // mini-player row lives inside the nav bar
                                // surface (one blur layer, no stacking).
                                val onMusicScreen =
                                    currentDestination?.route == MusicScreenDestination.route
                                val onNowPlayingScreen =
                                    currentDestination?.route == NowPlayingScreenDestination.route
                                // AmbaSU39: swipe-up-from-bottom-edge
                                // strip to reveal the nav over Terminal.
                                if (terminalActive && !navRevealed) {
                                    var swipeAcc by remember { mutableFloatStateOf(0f) }
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomCenter)
                                            .fillMaxWidth()
                                            .height(36.dp)
                                            .pointerInput(Unit) {
                                                detectVerticalDragGestures(
                                                    onDragStart = { swipeAcc = 0f },
                                                    onVerticalDrag = { change, dragAmount ->
                                                        change.consume()
                                                        swipeAcc += dragAmount
                                                        if (swipeAcc < -48f) {
                                                            com.rifsxd.ksunext.ui.screen.UtilitiesState.navRevealed = true
                                                        }
                                                    },
                                                )
                                            }
                                    )
                                }
                                AnimatedVisibility(
                                    visible = showBottomBar,
                                    modifier = Modifier.align(Alignment.BottomCenter),
                                    enter = slideInVertically(initialOffsetY = { it }, animationSpec = tween(com.rifsxd.ksunext.ui.customize.transitionDurationMs())) + fadeIn(animationSpec = tween(com.rifsxd.ksunext.ui.customize.transitionDurationMs())),
                                    exit = slideOutVertically(targetOffsetY = { it }, animationSpec = tween(com.rifsxd.ksunext.ui.customize.transitionDurationMs())) + fadeOut(animationSpec = tween(com.rifsxd.ksunext.ui.customize.transitionDurationMs()))
                                ) {
                                    val mergedDestinations = remember(fullFeatured) {
                                        BottomBarDestination.entries.filter { fullFeatured || !it.rootRequired }
                                    }
                                    val mergedBackStack by navController.currentBackStackEntryAsState()
                                    val mergedRoute = mergedBackStack?.destination?.route
                                    val mergedOnStack = mergedDestinations.map { destination ->
                                        navController.isRouteOnBackStackAsState(destination.direction).value
                                    }
                                    val mergedSelected = run {
                                        val exact = mergedDestinations.indexOfFirst { it.direction.route == mergedRoute }
                                        if (exact != -1) exact else mergedOnStack.indexOfLast { it }
                                    }
                                    if (mergedSelected != -1) lastValidNavbarSelection.value = mergedSelected
                                    com.rifsxd.ksunext.ui.customize.MergedNavBar(
                                        destinations = mergedDestinations,
                                        selectedIndex = if (mergedSelected != -1) mergedSelected else lastValidNavbarSelection.value,
                                        onSelect = { index ->
                                            val destination = mergedDestinations.getOrNull(index)
                                            if (destination != null && destination.direction.route != mergedRoute) {
                                                navigator.navigate(destination.direction) {
                                                    popUpTo(NavGraphs.root.startRoute) { saveState = true }
                                                    launchSingleTop = true
                                                    restoreState = true
                                                }
                                            }
                                        },
                                        backdrop = backdrop,
                                        moduleCount = moduleViewModel.moduleList.size,
                                        showMiniPlayer = com.rifsxd.ksunext.ui.customize.MusicPlayer.hasQueue &&
                                            !onMusicScreen && !onNowPlayingScreen,
                                        onOpenPlayer = { navigator.navigate(NowPlayingScreenDestination) }
                                    )
                                }
                            }
                            } // AmbaSU scaffold-wide locals provider
                        }
                    }
                }
                } // AmbaSU LocalCustomAppName provider
            }

            AppLockOverlay(amoledModeState.value)
            if (!appLockState.value) {
                com.rifsxd.ksunext.ui.customize.OnboardingOverlay()
                // AmbaSU30: bootloop conclusion wizard after a rescue.
                com.rifsxd.ksunext.ui.screen.BootConclusionHost()
            }
        } } // Box & setContent
    } // onCreate

    /**
     * AmbaSU10 lock overlay: PIN pad primary, biometric as optional
     * alternative. Legacy biometric-only users (no PIN set yet) keep the
     * old prompt until they set a PIN in Settings.
     */
    @Composable
    private fun AppLockOverlay(amoledMode: Boolean) {
        if (!appLockState.value) return
        KernelSUTheme(amoledMode = amoledMode) {
            Surface(modifier = Modifier.fillMaxSize()) {
                val pinSet = com.rifsxd.ksunext.ui.customize.PinLockManager.isPinSet(this@MainActivity)
                var pinError by remember { mutableStateOf<String?>(null) }
                var lockoutSec by remember {
                    mutableStateOf(com.rifsxd.ksunext.ui.customize.PinLockManager.lockoutSecondsLeft(this@MainActivity))
                }
                var biometricTried by remember { mutableStateOf(false) }

                fun unlock() {
                    appLockState.value = false
                    com.rifsxd.ksunext.ui.util.AppLockManager.unlock()
                    pendingIntent?.let {
                        handleIntent(it)
                        pendingIntent = null
                    }
                }

                fun promptBiometric(strongOnly: Boolean) {
                    com.rifsxd.ksunext.ui.util.BiometricAuthenticator(this@MainActivity)
                        .authenticate(
                            title = getString(R.string.biometric_prompt_subtitle),
                            subtitle = null,
                            strongOnly = strongOnly,
                            onSuccess = { unlock() },
                            onError = { err ->
                                if (pinSet) {
                                    pinError = err
                                } else {
                                    Toast.makeText(
                                        this@MainActivity,
                                        getString(R.string.auth_failed, err),
                                        Toast.LENGTH_SHORT
                                    ).show()
                                    finish()
                                }
                            }
                        )
                }

                // Timeout grace: resume within the timeout unlocks silently.
                val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
                DisposableEffect(lifecycleOwner) {
                    val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                        if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                            val prefs = getSharedPreferences("settings", MODE_PRIVATE)
                            val timeout = prefs.getLong("app_lock_timeout", 60000L)
                            if (!com.rifsxd.ksunext.ui.util.AppLockManager.shouldPrompt(timeout)) {
                                unlock()
                            }
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
                }

                val biometricEnabled = pinSet &&
                    com.rifsxd.ksunext.ui.customize.PinLockManager.isBiometricEnabled(this@MainActivity) &&
                    com.rifsxd.ksunext.ui.customize.PinLockManager.biometricAvailable(this@MainActivity)

                LaunchedEffect(Unit) {
                    if (!biometricTried) {
                        biometricTried = true
                        if (!pinSet) {
                            // Legacy path: biometric/device-credential prompt.
                            promptBiometric(strongOnly = false)
                        } else if (biometricEnabled) {
                            promptBiometric(strongOnly = true)
                        }
                    }
                }

                if (pinSet) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        com.rifsxd.ksunext.ui.customize.PinPad(
                            title = getString(R.string.ambasu_pin_unlock_title),
                            subtitle = getString(R.string.ambasu_pin_enter),
                            error = pinError,
                            lockedSeconds = lockoutSec,
                            showBiometric = biometricEnabled,
                            onBiometric = { promptBiometric(strongOnly = true) },
                            onSubmit = { pin ->
                                if (com.rifsxd.ksunext.ui.customize.PinLockManager.verify(this@MainActivity, pin)) {
                                    pinError = null
                                    unlock()
                                } else {
                                    lockoutSec = com.rifsxd.ksunext.ui.customize.PinLockManager
                                        .lockoutSecondsLeft(this@MainActivity)
                                    pinError = getString(R.string.ambasu_pin_wrong)
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    fun setAmoledMode(enabled: Boolean) {
        try {
            val prefs = getSharedPreferences("settings", MODE_PRIVATE)
            prefs.edit().putBoolean("enable_amoled", enabled).apply()
        } catch (_: Exception) {}
        amoledModeState.value = enabled
    }

    fun setNavBarEnabled(enabled: Boolean) {
        try {
            val prefs = getSharedPreferences("settings", MODE_PRIVATE)
            prefs.edit().putBoolean("enable_navbar", enabled).apply()
        } catch (_: Exception) {}
        navBarEnabled.value = enabled
    }

    override fun onStart() {
        super.onStart()
        com.rifsxd.ksunext.ui.util.AppLockManager.onActivityStart()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
        setIntent(intent)
    }

    override fun onStop() {
        super.onStop()
        com.rifsxd.ksunext.ui.util.AppLockManager.onActivityStop(this)
        val prefsInit = getSharedPreferences("settings", MODE_PRIVATE)
        if (prefsInit.getBoolean("enable_biometric_lock", false) ||
            com.rifsxd.ksunext.ui.customize.PinLockManager.isPinSet(this)
        ) {
            appLockState.value = true
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("appLockState", appLockState.value)

    }

    private fun handleIntent(intent: Intent) {
        if (appLockState.value) {
            pendingIntent = intent
            return
        }
        val shortcutType = intent.getStringExtra("shortcut_type")
        if (shortcutType == "module_action") {
            moduleActionId = intent.getStringExtra("module_id")
        }

        when (intent.action) {
            Intent.ACTION_VIEW -> {
                zipUri =
                    intent.data?.let { arrayListOf(it) }
                        ?: if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            intent.getParcelableArrayListExtra("uris", Uri::class.java)
                        } else {
                            @Suppress("DEPRECATION")
                            intent.getParcelableArrayListExtra("uris")
                        }
            }

            "ACTION_SETTINGS" -> navigateLoc = NavigateLocation.SETTINGS
            "ACTION_SUPERUSER" -> navigateLoc = NavigateLocation.SUPERUSER
            "ACTION_MODULES" -> navigateLoc = NavigateLocation.MODULES
            else -> { /* ignore other actions */ }
        }
    }
}


