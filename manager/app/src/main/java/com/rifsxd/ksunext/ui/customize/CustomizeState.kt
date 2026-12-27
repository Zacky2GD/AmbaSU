package com.rifsxd.ksunext.ui.customize

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.core.content.edit
import java.io.File

/**
 * Shared state contract for AmbaSU customization features.
 * Everything persists in the existing "settings" SharedPreferences plus
 * app-private files under filesDir/customize/.
 */
object CustomizePrefs {
    const val PREFS_NAME = "settings"

    // Wallpaper
    const val KEY_WALLPAPER_FILE = "amba_wallpaper_file"      // file name under filesDir/customize/wallpaper/
    const val KEY_WALLPAPER_KIND = "amba_wallpaper_kind"      // WallpaperKind name
    const val KEY_WALLPAPER_OPACITY = "amba_wallpaper_opacity" // Float 0f..1f (wallpaper visibility)

    // Theme color
    const val KEY_THEME_COLOR_MODE = "amba_theme_color_mode"  // ThemeColorMode name
    const val KEY_THEME_SEED = "amba_theme_seed"              // Int ARGB

    // Font
    const val KEY_FONT_FILE = "amba_font_file"                // file name under filesDir/customize/font/

    // App name + launcher alias
    const val KEY_CUSTOM_APP_NAME = "amba_custom_app_name"    // in-app display name ("" = default)
    const val KEY_LAUNCHER_PRESET = "amba_launcher_preset"    // preset id currently enabled
    const val KEY_ICON_CHOICE = "amba_icon_choice"            // IconChoice name

    // AmbaSU extras
    const val KEY_WALLPAPER_BLUR = "amba_wallpaper_blur"      // Float dp 0..25
    const val KEY_DARK_MODE = "amba_dark_mode"                // DarkModeChoice name
    const val KEY_DARK_START_HOUR = "amba_dark_start_hour"    // Int 0..23
    const val KEY_DARK_END_HOUR = "amba_dark_end_hour"        // Int 0..23
    const val KEY_ACCENT_GLOW = "amba_accent_glow"            // Boolean
    const val KEY_LIQUID_GLASS = "amba_liquid_glass"          // Boolean (liquid-glass material vs frosted tint)
    const val KEY_POPUP_BLUR = "amba_popup_blur"              // Boolean (backdrop blur on sheets/dialogs/popups)

    // Transitions
    const val KEY_TRANSITION_STYLE = "amba_transition_style"  // TransitionStyle name
    const val KEY_TRANSITION_SPEED = "amba_transition_speed"  // Float multiplier 0.5..2.0

    // Background effects (AmbaSU6)
    const val KEY_BG_EFFECT = "amba_bg_effect"                // BackgroundEffect name
    const val KEY_BG_EFFECT_INTENSITY = "amba_bg_effect_intensity" // Float 0..1

    // Music
    const val KEY_MUSIC_AUTOSTART = "amba_music_autostart"    // Boolean
    const val KEY_MUSIC_PLAYLIST = "amba_music_playlist"      // newline-separated file names under filesDir/customize/music/
    const val KEY_MUSIC_LAST_INDEX = "amba_music_last_index"  // Int
    const val KEY_MUSIC_LAST_POS = "amba_music_last_pos"      // Int ms
    const val KEY_MUSIC_SHUFFLE = "amba_music_shuffle"        // Boolean
    const val KEY_MUSIC_REPEAT = "amba_music_repeat"          // Boolean (repeat one)
    const val KEY_MUSIC_TITLES = "amba_music_titles"          // JSON object: fileName -> SAF display name (no extension)
    const val KEY_MUSIC_CROSSFADE = "amba_music_crossfade"    // Boolean, blend tracks (AmbaSU7)
    const val KEY_MUSIC_CROSSFADE_MS = "amba_music_crossfade_ms" // Int ms, 0..12000 (AmbaSU7)
    const val KEY_MUSIC_BACKGROUND = "amba_music_background"  // Boolean, keep playing in background (AmbaSU7)
    const val KEY_MUSIC_AUTO_LYRICS = "amba_music_auto_lyrics" // Boolean, idle Now Playing auto-opens fullscreen lyrics (AmbaSU13)

    // Custom loading animation (AmbaSU13)
    const val KEY_LOADING_KIND = "amba_loading_kind"          // LoadingKind name
    const val KEY_LOADING_FILE = "amba_loading_file"          // file name under filesDir/customize/loading/
    const val KEY_LOADING_TEXT_SIZE = "amba_loading_text_size" // LoadingTextSize name (AmbaSU24)

    // Global app text size (AmbaSU25, LSPosed video-matched default)
    const val KEY_APP_TEXT_SIZE = "amba_app_text_size"        // AppTextSize name

    // YouTube Music (InnerTube, unofficial)
    const val KEY_YT_VISITOR_DATA = "amba_yt_visitor_data"    // String, cached visitorData
    const val KEY_YT_API_KEY = "amba_yt_api_key"              // String, cached Innertube API key
    const val KEY_YT_COOKIES = "amba_yt_cookies"              // String, Cookie header value (app-private prefs only)
    const val KEY_YT_RADIO = "amba_yt_radio"                  // Boolean, autoplay radio continuation

    // AmbaSU10
    const val KEY_MUSIC_RECENTS = "amba_music_recents"        // JSON array of recent track descriptors (max 20)
    const val KEY_MUSIC_FAVORITES = "amba_music_favorites"    // JSON array of favorite track ids (videoId or fileName)
    const val KEY_MUSIC_PLAYS = "amba_music_plays"            // Int, total play count
    const val KEY_ONBOARDED = "amba_onboarded"                // Boolean, welcome tour finished/skipped
    const val KEY_PIN_HASH = "amba_pin_hash"                  // Base64 salted PIN hash (never plaintext)
    const val KEY_PIN_SALT = "amba_pin_salt"                  // Base64 PIN salt
    const val KEY_PIN_BIOMETRIC = "amba_pin_biometric"        // Boolean, biometric unlock alternative enabled
    const val KEY_PIN_FAILS = "amba_pin_fails"                // Int, consecutive wrong PIN attempts
    const val KEY_PIN_LOCKOUT_UNTIL = "amba_pin_lockout_until" // Long, epoch ms when PIN entry reopens

    // Motion blur (AmbaSU32): AGSL directional blur + adjuster.
    // Values mirror MotionBlurSettings.encode() keys.
    const val KEY_MOTION_BLUR_ENABLED = "amba_motion_blur_enabled"       // Boolean
    const val KEY_MOTION_BLUR_INTENSITY = "amba_motion_blur_intensity"   // Int 0..100
    const val KEY_MOTION_BLUR_DIRECTION = "amba_motion_blur_direction"   // MotionBlurDirection name
    const val KEY_MOTION_BLUR_TRANSITIONS = "amba_motion_blur_transitions" // Boolean surface
    const val KEY_MOTION_BLUR_NAV = "amba_motion_blur_nav"               // Boolean surface
    const val KEY_MOTION_BLUR_POPUPS = "amba_motion_blur_popups"         // Boolean surface
    const val KEY_MOTION_BLUR_SCROLL = "amba_motion_blur_scroll"         // Boolean surface
    const val KEY_MOTION_BLUR_BATTERY_GUARD = "amba_motion_blur_battery_guard" // Boolean
    const val KEY_MOTION_BLUR_SHUTTER = "amba_motion_blur_shutter"       // Int 0..100 trail
    const val KEY_MOTION_BLUR_SAMPLES = "amba_motion_blur_samples"       // Int 5..25
    const val KEY_MOTION_BLUR_EDGE_FOCUS = "amba_motion_blur_edge_focus" // Boolean
    const val KEY_MOTION_BLUR_EDGE_AMOUNT = "amba_motion_blur_edge_amount" // Int 0..100
    const val KEY_MOTION_BLUR_SENSITIVITY = "amba_motion_blur_sensitivity" // Int 0..100
    const val KEY_MOTION_BLUR_DEBUG = "amba_motion_blur_debug"       // Boolean readout overlay

    // Play Integrity checker (AmbaSU17)
    const val KEY_INTEGRITY_PROJECT = "amba_integrity_project" // String, Google Cloud project number (digits)

    fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun customizeDir(context: Context): File =
        File(context.filesDir, "customize").apply { mkdirs() }

    fun wallpaperDir(context: Context): File =
        File(customizeDir(context), "wallpaper").apply { mkdirs() }

    fun fontDir(context: Context): File =
        File(customizeDir(context), "font").apply { mkdirs() }

    fun musicDir(context: Context): File =
        File(customizeDir(context), "music").apply { mkdirs() }

    fun loadingDir(context: Context): File =
        File(customizeDir(context), "loading").apply { mkdirs() }
}

enum class LoadingKind { ORIGINAL, IMAGE, GIF, VIDEO }

/** AmbaSU24: text size for the Loading animation customization section. */
enum class LoadingTextSize(val fontScaleFactor: Float) {
    SMALL(0.85f), DEFAULT(1f), LARGE(1.18f)
}

/**
 * Global app text size. AmbaSU27: STANDARD (1.0) renders the
 * pic-1-measured default scale from Theme.kt; COMPACT/LARGE scale
 * around it. COMPACT is 0.92 (not v25's 0.85 global shrink, a
 * breakage suspect) so a saved COMPACT stays gentle.
 */
enum class AppTextSize(val fontScaleFactor: Float) {
    COMPACT(0.92f), STANDARD(1f), LARGE(1.12f)
}

enum class WallpaperKind { NONE, STATIC, GIF, VIDEO }

enum class ThemeColorMode { DEFAULT, DYNAMIC, CUSTOM, WALLPAPER }

enum class IconChoice { PERSON, KERNELSU }

enum class DarkModeChoice { SYSTEM, LIGHT, DARK, SCHEDULE }

enum class TransitionStyle { SLIDE, FADE, SCALE, SHARED_AXIS, BLUR }

enum class BackgroundEffect { NONE, RAIN, SNOW, SAKURA, FIREFLIES, BUBBLES, LEAVES, CONFETTI, MATRIX, WATERDROPS }

/** Launcher-name presets. Alias component names are ".alias.<id>" (person icon) and ".alias.<id>Ksu" (KernelSU icon). */
data class LauncherPreset(val id: String, val label: String)

val LauncherPresets: List<LauncherPreset> = listOf(
    LauncherPreset("AmbaSU", "AmbaSU"),
    LauncherPreset("KernelSU", "KernelSU"),
    LauncherPreset("NiggaSU", "NiggaSU"),
    LauncherPreset("Amba", "Amba"),
    LauncherPreset("KingSU", "KingSU"),
    LauncherPreset("RootSU", "RootSU"),
    LauncherPreset("MySU", "MySU"),
    LauncherPreset("RootManager", "Root Manager"),
)

fun launcherAliasComponent(presetId: String, icon: IconChoice): String =
    if (icon == IconChoice.KERNELSU) ".alias.${presetId}Ksu" else ".alias.$presetId"

/** In-app display name; falls back to the default label when unset. */
val LocalCustomAppName = compositionLocalOf { "AmbaSU" }

/**
 * Live runtime mirror of the persisted customization state. MainActivity
 * initializes it from prefs; settings sections update both prefs and this
 * holder so the theme/wallpaper react without an activity restart.
 */
object CustomizeRuntime {
    var wallpaperKind by mutableStateOf(WallpaperKind.NONE)
    var wallpaperFileName by mutableStateOf<String?>(null)
    var wallpaperOpacity by mutableStateOf(0.85f)
    var themeColorMode by mutableStateOf(ThemeColorMode.DYNAMIC)
    var themeSeed by mutableStateOf<Color?>(null)
    var customAppName by mutableStateOf("")
    var fontVersion by mutableStateOf(0) // bump to force font reload
    var wallpaperBlur by mutableStateOf(0f) // dp
    var darkModeChoice by mutableStateOf(DarkModeChoice.SYSTEM)
    var darkStartHour by mutableStateOf(18)
    var darkEndHour by mutableStateOf(6)
    var accentGlow by mutableStateOf(false)
    var liquidGlass by mutableStateOf(true)
    var popupBlur by mutableStateOf(true)
    var transitionStyle by mutableStateOf(defaultTransitionStyle())
    var transitionSpeed by mutableStateOf(1f)
    var bgEffect by mutableStateOf(BackgroundEffect.NONE)
    var bgEffectIntensity by mutableStateOf(0.6f)
    var loadingKind by mutableStateOf(LoadingKind.ORIGINAL)
    var loadingFileName by mutableStateOf<String?>(null)
    var loadingVersion by mutableStateOf(0) // bump to force loading-media reload
    var loadingTextSize by mutableStateOf(LoadingTextSize.DEFAULT)
    var appTextSize by mutableStateOf(AppTextSize.STANDARD)
    var motionBlur by mutableStateOf(MotionBlurSettings.DEFAULT)

    fun init(context: Context) {
        val p = CustomizePrefs.prefs(context)
        wallpaperKind = p.wallpaperKind()
        wallpaperFileName = p.getString(CustomizePrefs.KEY_WALLPAPER_FILE, null)
        wallpaperOpacity = p.wallpaperOpacity()
        themeColorMode = p.themeColorMode()
        themeSeed = p.themeSeedColor()
        customAppName = p.customAppName()
        wallpaperBlur = p.wallpaperBlur()
        darkModeChoice = p.darkModeChoice()
        darkStartHour = p.getInt(CustomizePrefs.KEY_DARK_START_HOUR, 18).coerceIn(0, 23)
        darkEndHour = p.getInt(CustomizePrefs.KEY_DARK_END_HOUR, 6).coerceIn(0, 23)
        accentGlow = p.getBoolean(CustomizePrefs.KEY_ACCENT_GLOW, false)
        liquidGlass = p.getBoolean(CustomizePrefs.KEY_LIQUID_GLASS, true)
        popupBlur = p.getBoolean(CustomizePrefs.KEY_POPUP_BLUR, true)
        transitionStyle = p.transitionStyle()
        transitionSpeed = p.transitionSpeed()
        bgEffect = p.bgEffect()
        bgEffectIntensity = p.bgEffectIntensity()
        loadingKind = p.loadingKind()
        loadingFileName = p.getString(CustomizePrefs.KEY_LOADING_FILE, null)
        loadingTextSize = p.loadingTextSize()
        appTextSize = p.appTextSize()
        motionBlur = p.motionBlurSettings()
        MotionBlurGuard.init(context)
    }

    /** AmbaSU24: persist + apply the loading-section text size. */
    fun setLoadingTextSize(context: Context, size: LoadingTextSize) {
        loadingTextSize = size
        CustomizePrefs.prefs(context).edit {
            putString(CustomizePrefs.KEY_LOADING_TEXT_SIZE, size.name)
        }
    }

    /** AmbaSU25: persist + apply the global app text size. */
    fun setAppTextSize(context: Context, size: AppTextSize) {
        appTextSize = size
        CustomizePrefs.prefs(context).edit {
            putString(CustomizePrefs.KEY_APP_TEXT_SIZE, size.name)
        }
    }

    fun displayName(): String = customAppName.ifBlank { "AmbaSU" }

    /** Effective dark-mode decision, honoring the schedule when selected. */
    fun effectiveDark(systemDark: Boolean): Boolean = when (darkModeChoice) {
        DarkModeChoice.SYSTEM -> systemDark
        DarkModeChoice.LIGHT -> false
        DarkModeChoice.DARK -> true
        DarkModeChoice.SCHEDULE -> {
            val hour = java.time.LocalTime.now().hour
            if (darkStartHour == darkEndHour) systemDark
            else if (darkStartHour < darkEndHour) hour in darkStartHour until darkEndHour
            else hour >= darkStartHour || hour < darkEndHour
        }
    }
}

fun SharedPreferences.wallpaperKind(): WallpaperKind =
    runCatching { WallpaperKind.valueOf(getString(CustomizePrefs.KEY_WALLPAPER_KIND, WallpaperKind.NONE.name)!!) }
        .getOrDefault(WallpaperKind.NONE)

fun SharedPreferences.wallpaperFile(context: Context): File? {
    val name = getString(CustomizePrefs.KEY_WALLPAPER_FILE, null) ?: return null
    val f = File(CustomizePrefs.wallpaperDir(context), name)
    return if (f.exists()) f else null
}

fun SharedPreferences.wallpaperOpacity(): Float =
    getFloat(CustomizePrefs.KEY_WALLPAPER_OPACITY, 0.85f).coerceIn(0f, 1f)

fun SharedPreferences.themeColorMode(): ThemeColorMode =
    runCatching { ThemeColorMode.valueOf(getString(CustomizePrefs.KEY_THEME_COLOR_MODE, ThemeColorMode.DYNAMIC.name)!!) }
        .getOrDefault(ThemeColorMode.DYNAMIC)

fun SharedPreferences.themeSeedColor(): Color? {
    if (!contains(CustomizePrefs.KEY_THEME_SEED)) return null
    return Color(getInt(CustomizePrefs.KEY_THEME_SEED, 0))
}

fun SharedPreferences.fontFile(context: Context): File? {
    val name = getString(CustomizePrefs.KEY_FONT_FILE, null) ?: return null
    val f = File(CustomizePrefs.fontDir(context), name)
    return if (f.exists()) f else null
}

fun SharedPreferences.customAppName(): String =
    getString(CustomizePrefs.KEY_CUSTOM_APP_NAME, "")?.trim().orEmpty()

fun SharedPreferences.launcherPreset(): String =
    getString(CustomizePrefs.KEY_LAUNCHER_PRESET, "AmbaSU") ?: "AmbaSU"

fun SharedPreferences.iconChoice(): IconChoice =
    runCatching { IconChoice.valueOf(getString(CustomizePrefs.KEY_ICON_CHOICE, IconChoice.PERSON.name)!!) }
        .getOrDefault(IconChoice.PERSON)

fun SharedPreferences.wallpaperBlur(): Float =
    getFloat(CustomizePrefs.KEY_WALLPAPER_BLUR, 0f).coerceIn(0f, 25f)

fun SharedPreferences.darkModeChoice(): DarkModeChoice =
    runCatching { DarkModeChoice.valueOf(getString(CustomizePrefs.KEY_DARK_MODE, DarkModeChoice.SYSTEM.name)!!) }
        .getOrDefault(DarkModeChoice.SYSTEM)

fun SharedPreferences.musicAutoStart(): Boolean =
    getBoolean(CustomizePrefs.KEY_MUSIC_AUTOSTART, false)

fun SharedPreferences.loadingKind(): LoadingKind =
    runCatching { LoadingKind.valueOf(getString(CustomizePrefs.KEY_LOADING_KIND, LoadingKind.ORIGINAL.name)!!) }
        .getOrDefault(LoadingKind.ORIGINAL)

fun SharedPreferences.loadingTextSize(): LoadingTextSize =
    runCatching { LoadingTextSize.valueOf(getString(CustomizePrefs.KEY_LOADING_TEXT_SIZE, LoadingTextSize.DEFAULT.name)!!) }
        .getOrDefault(LoadingTextSize.DEFAULT)

fun SharedPreferences.appTextSize(): AppTextSize =
    runCatching { AppTextSize.valueOf(getString(CustomizePrefs.KEY_APP_TEXT_SIZE, AppTextSize.STANDARD.name)!!) }
        .getOrDefault(AppTextSize.STANDARD)

fun SharedPreferences.loadingFile(context: Context): File? {
    val name = getString(CustomizePrefs.KEY_LOADING_FILE, null) ?: return null
    val f = File(CustomizePrefs.loadingDir(context), name)
    return if (f.exists()) f else null
}

fun SharedPreferences.musicPlaylist(): List<String> =
    getString(CustomizePrefs.KEY_MUSIC_PLAYLIST, "")
        ?.split("\n")?.map { it.trim() }?.filter { it.isNotEmpty() }
        ?: emptyList()

fun SharedPreferences.saveMusicPlaylist(names: List<String>) {
    edit { putString(CustomizePrefs.KEY_MUSIC_PLAYLIST, names.joinToString("\n")) }
}

/**
 * AmbaSU26 default transition per theme variant: LSPosed fades,
 * v22 slides. An explicitly saved style still wins (BLUR now maps
 * to fade + slight scale; the v25 host blur is gone).
 */
fun defaultTransitionStyle(): TransitionStyle =
    if (com.rifsxd.ksunext.ui.theme.ThemeVariant.isV22) TransitionStyle.SLIDE
    else TransitionStyle.FADE

fun SharedPreferences.transitionStyle(): TransitionStyle =
    runCatching { TransitionStyle.valueOf(getString(CustomizePrefs.KEY_TRANSITION_STYLE, defaultTransitionStyle().name)!!) }
        .getOrDefault(defaultTransitionStyle())

fun SharedPreferences.transitionSpeed(): Float =
    getFloat(CustomizePrefs.KEY_TRANSITION_SPEED, 1f).coerceIn(0.5f, 2f)

fun SharedPreferences.bgEffect(): BackgroundEffect =
    runCatching { BackgroundEffect.valueOf(getString(CustomizePrefs.KEY_BG_EFFECT, BackgroundEffect.NONE.name)!!) }
        .getOrDefault(BackgroundEffect.NONE)

fun SharedPreferences.bgEffectIntensity(): Float =
    getFloat(CustomizePrefs.KEY_BG_EFFECT_INTENSITY, 0.6f).coerceIn(0f, 1f)

/** fileName -> SAF display name (extension stripped), captured at import time. */
fun SharedPreferences.musicTitles(): Map<String, String> {
    val raw = getString(CustomizePrefs.KEY_MUSIC_TITLES, null) ?: return emptyMap()
    return runCatching {
        val o = org.json.JSONObject(raw)
        buildMap { o.keys().forEach { k -> put(k, o.optString(k)) } }
    }.getOrDefault(emptyMap())
}

fun SharedPreferences.saveMusicTitles(titles: Map<String, String>) {
    val o = org.json.JSONObject()
    titles.forEach { (k, v) -> o.put(k, v) }
    edit { putString(CustomizePrefs.KEY_MUSIC_TITLES, o.toString()) }
}

/** AmbaSU33: persisted motion-blur settings. Enabled defaults OFF;
 * a stored v32 choice (key present) is respected as-is. */
fun SharedPreferences.motionBlurSettings(): MotionBlurSettings =
    MotionBlurSettings.decode(
        mapOf(
            "enabled" to if (contains(CustomizePrefs.KEY_MOTION_BLUR_ENABLED))
                getBoolean(CustomizePrefs.KEY_MOTION_BLUR_ENABLED, false).toString() else null,
            "intensity" to if (contains(CustomizePrefs.KEY_MOTION_BLUR_INTENSITY))
                getInt(CustomizePrefs.KEY_MOTION_BLUR_INTENSITY, 60).toString() else null,
            "direction" to getString(CustomizePrefs.KEY_MOTION_BLUR_DIRECTION, null),
            "transitions" to if (contains(CustomizePrefs.KEY_MOTION_BLUR_TRANSITIONS))
                getBoolean(CustomizePrefs.KEY_MOTION_BLUR_TRANSITIONS, true).toString() else null,
            "nav" to if (contains(CustomizePrefs.KEY_MOTION_BLUR_NAV))
                getBoolean(CustomizePrefs.KEY_MOTION_BLUR_NAV, true).toString() else null,
            "popups" to if (contains(CustomizePrefs.KEY_MOTION_BLUR_POPUPS))
                getBoolean(CustomizePrefs.KEY_MOTION_BLUR_POPUPS, true).toString() else null,
            "scroll" to if (contains(CustomizePrefs.KEY_MOTION_BLUR_SCROLL))
                getBoolean(CustomizePrefs.KEY_MOTION_BLUR_SCROLL, true).toString() else null,
            "battery_saver_guard" to if (contains(CustomizePrefs.KEY_MOTION_BLUR_BATTERY_GUARD))
                getBoolean(CustomizePrefs.KEY_MOTION_BLUR_BATTERY_GUARD, true).toString() else null,
            "shutter" to if (contains(CustomizePrefs.KEY_MOTION_BLUR_SHUTTER))
                getInt(CustomizePrefs.KEY_MOTION_BLUR_SHUTTER, 55).toString() else null,
            "samples" to if (contains(CustomizePrefs.KEY_MOTION_BLUR_SAMPLES))
                getInt(CustomizePrefs.KEY_MOTION_BLUR_SAMPLES, 13).toString() else null,
            "edge_focus" to if (contains(CustomizePrefs.KEY_MOTION_BLUR_EDGE_FOCUS))
                getBoolean(CustomizePrefs.KEY_MOTION_BLUR_EDGE_FOCUS, true).toString() else null,
            "edge_amount" to if (contains(CustomizePrefs.KEY_MOTION_BLUR_EDGE_AMOUNT))
                getInt(CustomizePrefs.KEY_MOTION_BLUR_EDGE_AMOUNT, 55).toString() else null,
            "sensitivity" to if (contains(CustomizePrefs.KEY_MOTION_BLUR_SENSITIVITY))
                getInt(CustomizePrefs.KEY_MOTION_BLUR_SENSITIVITY, 55).toString() else null,
            "debug_readout" to if (contains(CustomizePrefs.KEY_MOTION_BLUR_DEBUG))
                getBoolean(CustomizePrefs.KEY_MOTION_BLUR_DEBUG, false).toString() else null,
        )
    )

/** AmbaSU32: persist + live-apply motion-blur settings. */
fun CustomizeRuntime.setMotionBlur(context: Context, settings: MotionBlurSettings) {
    motionBlur = settings
    CustomizePrefs.prefs(context).edit {
        putBoolean(CustomizePrefs.KEY_MOTION_BLUR_ENABLED, settings.enabled)
        putInt(CustomizePrefs.KEY_MOTION_BLUR_INTENSITY, settings.intensity.coerceIn(0, 100))
        putString(CustomizePrefs.KEY_MOTION_BLUR_DIRECTION, settings.direction.name)
        putBoolean(CustomizePrefs.KEY_MOTION_BLUR_TRANSITIONS, settings.transitions)
        putBoolean(CustomizePrefs.KEY_MOTION_BLUR_NAV, settings.nav)
        putBoolean(CustomizePrefs.KEY_MOTION_BLUR_POPUPS, settings.popups)
        putBoolean(CustomizePrefs.KEY_MOTION_BLUR_SCROLL, settings.scroll)
        putBoolean(CustomizePrefs.KEY_MOTION_BLUR_BATTERY_GUARD, settings.batterySaverGuard)
        putInt(CustomizePrefs.KEY_MOTION_BLUR_SHUTTER, settings.shutter.coerceIn(0, 100))
        putInt(CustomizePrefs.KEY_MOTION_BLUR_SAMPLES, settings.samples.coerceIn(5, 25))
        putBoolean(CustomizePrefs.KEY_MOTION_BLUR_EDGE_FOCUS, settings.edgeFocus)
        putInt(CustomizePrefs.KEY_MOTION_BLUR_EDGE_AMOUNT, settings.edgeAmount.coerceIn(0, 100))
        putInt(CustomizePrefs.KEY_MOTION_BLUR_SENSITIVITY, settings.sensitivity.coerceIn(0, 100))
        putBoolean(CustomizePrefs.KEY_MOTION_BLUR_DEBUG, settings.debugReadout)
    }
}
