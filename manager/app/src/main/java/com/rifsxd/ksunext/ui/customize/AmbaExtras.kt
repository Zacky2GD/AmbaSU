package com.rifsxd.ksunext.ui.customize

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.rifsxd.ksunext.R
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import com.rifsxd.ksunext.ui.component.SwitchItem
import com.rifsxd.ksunext.ui.util.LocalSnackbarHost
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.RadioButtonPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.io.File

// ---------------------------------------------------------------------------
// Dark-mode schedule
// ---------------------------------------------------------------------------

@Composable
fun DarkModeSection() {
    val context = LocalContext.current
    val prefs = remember { CustomizePrefs.prefs(context) }
    var showSheet by remember { mutableStateOf(false) }
    val choice = CustomizeRuntime.darkModeChoice

    ArrowPreference(
        title = stringResource(R.string.ambasu_dark_mode),
        summary = when (choice) {
            DarkModeChoice.SYSTEM -> stringResource(R.string.ambasu_dark_follow_system)
            DarkModeChoice.LIGHT -> stringResource(R.string.ambasu_dark_always_light)
            DarkModeChoice.DARK -> stringResource(R.string.ambasu_dark_always_dark)
            DarkModeChoice.SCHEDULE ->
                stringResource(R.string.ambasu_dark_range, CustomizeRuntime.darkStartHour, CustomizeRuntime.darkEndHour)
        },
        startAction = { Icon(Icons.Filled.DarkMode, stringResource(R.string.ambasu_dark_mode)) },
        onClick = { showSheet = true }
    )

    if (showSheet) {
        com.rifsxd.ksunext.ui.customize.AmbaGlassSheet(
            show = true,
            title = stringResource(R.string.ambasu_dark_mode),
            onDismissRequest = { showSheet = false }
        ) {
            Column(modifier = Modifier.padding(bottom = 24.dp)) {
                fun pick(c: DarkModeChoice) {
                    CustomizeRuntime.darkModeChoice = c
                    prefs.edit { putString(CustomizePrefs.KEY_DARK_MODE, c.name) }
                }
                RadioButtonPreference(
                    title = stringResource(R.string.ambasu_dark_follow_system),
                    selected = choice == DarkModeChoice.SYSTEM,
                    onClick = { pick(DarkModeChoice.SYSTEM) }
                )
                RadioButtonPreference(
                    title = stringResource(R.string.ambasu_dark_always_light),
                    selected = choice == DarkModeChoice.LIGHT,
                    onClick = { pick(DarkModeChoice.LIGHT) }
                )
                RadioButtonPreference(
                    title = stringResource(R.string.ambasu_dark_always_dark),
                    selected = choice == DarkModeChoice.DARK,
                    onClick = { pick(DarkModeChoice.DARK) }
                )
                RadioButtonPreference(
                    title = stringResource(R.string.ambasu_dark_schedule),
                    selected = choice == DarkModeChoice.SCHEDULE,
                    onClick = { pick(DarkModeChoice.SCHEDULE) }
                )

                if (choice == DarkModeChoice.SCHEDULE) {
                    HourSlider(
                        label = stringResource(R.string.ambasu_dark_starts),
                        hour = CustomizeRuntime.darkStartHour,
                        onHourChange = { h ->
                            CustomizeRuntime.darkStartHour = h
                            prefs.edit { putInt(CustomizePrefs.KEY_DARK_START_HOUR, h) }
                        }
                    )
                    HourSlider(
                        label = stringResource(R.string.ambasu_dark_ends),
                        hour = CustomizeRuntime.darkEndHour,
                        onHourChange = { h ->
                            CustomizeRuntime.darkEndHour = h
                            prefs.edit { putInt(CustomizePrefs.KEY_DARK_END_HOUR, h) }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun HourSlider(label: String, hour: Int, onHourChange: (Int) -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth()) {
            Text(label)
            Spacer(Modifier.weight(1f))
            Text(
                text = "%02d:00".format(hour),
                color = MiuixTheme.colorScheme.primary
            )
        }
        Slider(
            value = hour.toFloat(),
            onValueChange = { onHourChange(it.toInt().coerceIn(0, 23)) },
            valueRange = 0f..23f,
            steps = 22,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

// ---------------------------------------------------------------------------
// Liquid glass material treatment (nav bar, now-playing strip, glass actions)
// ---------------------------------------------------------------------------

/**
 * Glass material for AmbaSU's floating surfaces.
 * Liquid glass ON: dialog-grade glass with a moderate blur. OFF: frosted
 * thin glass. AmbaSU5 recalibration: blur radii and seed-tint strength
 * were pulled down — the AmbaSU4 values (40dp blur, 0.20 seed SoftLight)
 * contributed to the blown-out white wash on sheets.
 */
fun ambaGlassMaterial(dark: Boolean, liquid: Boolean, seed: Color?): top.yukonga.miuix.kmp.material.GlassMaterial {
    val base = if (liquid) {
        if (dark) top.yukonga.miuix.kmp.material.GlassMaterials.DialogGlassDark
        else top.yukonga.miuix.kmp.material.GlassMaterials.DialogGlassLight
    } else {
        if (dark) top.yukonga.miuix.kmp.material.GlassMaterials.PuredThinGlassDark
        else top.yukonga.miuix.kmp.material.GlassMaterials.PuredThinGlassLight
    }
    val tintLayer = if (seed != null) {
        base.second?.copy(
            color = seed.copy(alpha = if (liquid) 0.10f else 0.07f),
            mode = top.yukonga.miuix.kmp.material.GlassColorBlendMode.SoftLight
        )
    } else null
    val tinted = if (tintLayer != null) base.copy(second = tintLayer) else base
    return tinted.copy(blurRadius = if (liquid) 30.dp else 20.dp)
}

/**
 * Glass style for AmbaSU's floating surfaces. The style carries the shader
 * blur/refraction/reflect parameters, so the liquid-glass toggle MUST swap
 * it — changing only the material left ON/OFF visually identical.
 *
 * AmbaSU5 root-cause fix: AmbaSU4's liquid branch always used
 * CommonLargeDemibold, a LIGHT style (white inner tint, colorWhite 0.9,
 * reflect lighten 1.0, light intensity 2.0), even in dark mode — that is
 * what rendered the music sheet as a blown-out white wash over the dark
 * UI. The style is now dark-aware and exposure-calibrated: dark presets
 * in dark mode, reflect lighten and light intensity cut roughly in half,
 * moderate blur, refraction kept tasteful. ON vs OFF remains a clear
 * difference (refractive edge + stronger blur vs plain frosted) without
 * either state blowing out to white in dark mode.
 */
fun ambaGlassStyle(dark: Boolean, liquid: Boolean): top.yukonga.miuix.kmp.material.GlassStyle {
    val styles = top.yukonga.miuix.kmp.material.GlassStyles
    return if (liquid) {
        val base = if (dark) styles.CommonMediumBoldDark else styles.CommonMediumBoldLight
        base.copy(
            reflect = top.yukonga.miuix.kmp.material.GlassReflect(
                lighten = if (dark) 0.30f else 0.35f,
                strength = 0.65f
            ),
            // AmbaSU10 polish (pics4-6): stronger refractive edge + specular
            // pop, dark exposure caps from AmbaSU5 kept (lighten <= 0.30).
            blur = top.yukonga.miuix.kmp.material.GlassBlur(95f, 380f),
            // AmbaSU24: much stronger edge ray-bending so backdrop
            // content visibly lenses at the rim (real liquid glass).
            refract = top.yukonga.miuix.kmp.material.GlassRefract(9.0f),
            light = base.light.copy(intensity = 1.45f, oppositeIntensity = 0.85f)
        )
    } else {
        val base = if (dark) styles.CommonMediumRegularDark else styles.CommonMediumRegularLowLight
        base.copy(
            reflect = top.yukonga.miuix.kmp.material.GlassReflect(
                lighten = if (dark) 0.12f else 0.15f,
                strength = 0.35f
            ),
            blur = top.yukonga.miuix.kmp.material.GlassBlur(45f, 260f),
            refract = top.yukonga.miuix.kmp.material.GlassRefract(2.8f),
            light = base.light.copy(intensity = 0.85f, oppositeIntensity = 0.55f)
        )
    }
}

/** Specular edge stroke: middle highlight for liquid glass, small for frosted. */
fun ambaGlassStroke(dark: Boolean, liquid: Boolean): top.yukonga.miuix.kmp.material.EdgeStroke =
    if (liquid) {
        if (dark) top.yukonga.miuix.kmp.material.GlassEdgeStrokes.MiddleDark
        else top.yukonga.miuix.kmp.material.GlassEdgeStrokes.MiddleLight
    } else {
        if (dark) top.yukonga.miuix.kmp.material.GlassEdgeStrokes.SmallDark
        else top.yukonga.miuix.kmp.material.GlassEdgeStrokes.SmallLight
    }

@Composable
fun LiquidGlassSection() {
    val context = LocalContext.current
    val prefs = remember { CustomizePrefs.prefs(context) }
    SwitchItem(
        icon = Icons.Filled.WbSunny,
        title = stringResource(R.string.ambasu_liquid_glass),
        summary = stringResource(R.string.ambasu_liquid_glass_summary),
        checked = CustomizeRuntime.liquidGlass
    ) { checked ->
        CustomizeRuntime.liquidGlass = checked
        prefs.edit { putBoolean(CustomizePrefs.KEY_LIQUID_GLASS, checked) }
    }
}

// ---------------------------------------------------------------------------
// Accent glow
// ---------------------------------------------------------------------------

@Composable
fun AccentGlowSection() {
    val context = LocalContext.current
    val prefs = remember { CustomizePrefs.prefs(context) }
    SwitchItem(
        icon = Icons.Filled.WbSunny,
        title = stringResource(R.string.ambasu_accent_glow),
        summary = stringResource(R.string.ambasu_accent_glow_summary),
        checked = CustomizeRuntime.accentGlow
    ) { checked ->
        CustomizeRuntime.accentGlow = checked
        prefs.edit { putBoolean(CustomizePrefs.KEY_ACCENT_GLOW, checked) }
    }
}

/** Ambient radial glow in the theme seed/primary color, drawn over the wallpaper. */
@Composable
fun AccentGlowOverlay(modifier: Modifier = Modifier) {
    if (!CustomizeRuntime.accentGlow) return
    val color = CustomizeRuntime.themeSeed ?: MiuixTheme.colorScheme.primary
    Box(
        modifier = modifier.background(
            Brush.radialGradient(
                colors = listOf(color.copy(alpha = 0.28f), Color.Transparent),
                center = Offset(0.5f, 0.08f),
                radius = 900f
            )
        )
    )
}

// ---------------------------------------------------------------------------
// Customization profile export / import (JSON via SAF)
// ---------------------------------------------------------------------------

private fun buildProfileJson(context: Context): String {
    val p = CustomizePrefs.prefs(context)
    val o = JSONObject()
    o.put("amba_profile_version", 1)
    o.put("wallpaper_file", p.getString(CustomizePrefs.KEY_WALLPAPER_FILE, "") ?: "")
    o.put("wallpaper_kind", p.wallpaperKind().name)
    o.put("wallpaper_opacity", p.wallpaperOpacity().toDouble())
    o.put("wallpaper_blur", p.wallpaperBlur().toDouble())
    o.put("theme_color_mode", p.themeColorMode().name)
    if (p.contains(CustomizePrefs.KEY_THEME_SEED)) {
        o.put("theme_seed", p.getInt(CustomizePrefs.KEY_THEME_SEED, 0))
    }
    o.put("font_file", p.getString(CustomizePrefs.KEY_FONT_FILE, "") ?: "")
    o.put("custom_app_name", p.customAppName())
    o.put("launcher_preset", p.launcherPreset())
    o.put("icon_choice", p.iconChoice().name)
    o.put("music_autostart", p.musicAutoStart())
    o.put("music_playlist", org.json.JSONArray(p.musicPlaylist()))
    o.put("music_shuffle", p.getBoolean(CustomizePrefs.KEY_MUSIC_SHUFFLE, false))
    o.put("music_repeat", p.getBoolean(CustomizePrefs.KEY_MUSIC_REPEAT, false))
    o.put("dark_mode", p.darkModeChoice().name)
    o.put("dark_start_hour", p.getInt(CustomizePrefs.KEY_DARK_START_HOUR, 18))
    o.put("dark_end_hour", p.getInt(CustomizePrefs.KEY_DARK_END_HOUR, 6))
    o.put("accent_glow", p.getBoolean(CustomizePrefs.KEY_ACCENT_GLOW, false))
    o.put("liquid_glass", p.getBoolean(CustomizePrefs.KEY_LIQUID_GLASS, true))
    o.put("popup_blur", p.getBoolean(CustomizePrefs.KEY_POPUP_BLUR, true))
    o.put("yt_radio", p.getBoolean(CustomizePrefs.KEY_YT_RADIO, true))
    o.put("music_crossfade", p.getBoolean(CustomizePrefs.KEY_MUSIC_CROSSFADE, true))
    o.put("music_crossfade_ms", p.getInt(CustomizePrefs.KEY_MUSIC_CROSSFADE_MS, 5000))
    o.put("music_background", p.getBoolean(CustomizePrefs.KEY_MUSIC_BACKGROUND, true))
    o.put("transition_style", p.transitionStyle().name)
    o.put("transition_speed", p.transitionSpeed().toDouble())
    o.put("bg_effect", p.bgEffect().name)
    o.put("bg_effect_intensity", p.bgEffectIntensity().toDouble())
    // AmbaSU32 motion blur
    val mb = p.motionBlurSettings()
    o.put("motion_blur_enabled", mb.enabled)
    o.put("motion_blur_intensity", mb.intensity)
    o.put("motion_blur_direction", mb.direction.name)
    o.put("motion_blur_transitions", mb.transitions)
    o.put("motion_blur_nav", mb.nav)
    o.put("motion_blur_popups", mb.popups)
    o.put("motion_blur_scroll", mb.scroll)
    o.put("motion_blur_battery_guard", mb.batterySaverGuard)
    o.put("motion_blur_shutter", mb.shutter)
    o.put("motion_blur_samples", mb.samples)
    o.put("motion_blur_edge_focus", mb.edgeFocus)
    o.put("motion_blur_edge_amount", mb.edgeAmount)
    o.put("motion_blur_sensitivity", mb.sensitivity)
    o.put("music_titles", org.json.JSONObject(p.musicTitles()))
    return o.toString(2)
}

private fun applyProfileJson(context: Context, json: String): Boolean {
    return runCatching {
        val o = JSONObject(json)
        val p = CustomizePrefs.prefs(context)
        p.edit {
            // Wallpaper/font are referenced by filename: only apply when the
            // media file already exists in this install's customize storage.
            val wpFile = o.optString("wallpaper_file", "")
            if (wpFile.isNotBlank() && File(CustomizePrefs.wallpaperDir(context), wpFile).exists()) {
                putString(CustomizePrefs.KEY_WALLPAPER_FILE, wpFile)
                putString(CustomizePrefs.KEY_WALLPAPER_KIND, o.optString("wallpaper_kind", WallpaperKind.NONE.name))
            }
            if (o.has("wallpaper_opacity")) putFloat(CustomizePrefs.KEY_WALLPAPER_OPACITY, o.optDouble("wallpaper_opacity", 0.85).toFloat())
            if (o.has("wallpaper_blur")) putFloat(CustomizePrefs.KEY_WALLPAPER_BLUR, o.optDouble("wallpaper_blur", 0.0).toFloat())
            if (o.has("theme_color_mode")) putString(CustomizePrefs.KEY_THEME_COLOR_MODE, o.optString("theme_color_mode"))
            if (o.has("theme_seed")) putInt(CustomizePrefs.KEY_THEME_SEED, o.optInt("theme_seed"))
            val fontFile = o.optString("font_file", "")
            if (fontFile.isNotBlank() && File(CustomizePrefs.fontDir(context), fontFile).exists()) {
                putString(CustomizePrefs.KEY_FONT_FILE, fontFile)
            }
            if (o.has("custom_app_name")) putString(CustomizePrefs.KEY_CUSTOM_APP_NAME, o.optString("custom_app_name"))
            if (o.has("music_autostart")) putBoolean(CustomizePrefs.KEY_MUSIC_AUTOSTART, o.optBoolean("music_autostart", false))
            if (o.has("music_shuffle")) putBoolean(CustomizePrefs.KEY_MUSIC_SHUFFLE, o.optBoolean("music_shuffle", false))
            if (o.has("music_repeat")) putBoolean(CustomizePrefs.KEY_MUSIC_REPEAT, o.optBoolean("music_repeat", false))
            // Playlist tracks are referenced by filename: keep only files
            // that already exist in this install's music storage.
            o.optJSONArray("music_playlist")?.let { arr ->
                val names = (0 until arr.length()).mapNotNull { i ->
                    arr.optString(i).takeIf { name ->
                        name.isNotBlank() && File(CustomizePrefs.musicDir(context), name).exists()
                    }
                }
                putString(CustomizePrefs.KEY_MUSIC_PLAYLIST, names.joinToString("\n"))
            }
            if (o.has("dark_mode")) putString(CustomizePrefs.KEY_DARK_MODE, o.optString("dark_mode"))
            if (o.has("dark_start_hour")) putInt(CustomizePrefs.KEY_DARK_START_HOUR, o.optInt("dark_start_hour", 18))
            if (o.has("dark_end_hour")) putInt(CustomizePrefs.KEY_DARK_END_HOUR, o.optInt("dark_end_hour", 6))
            if (o.has("accent_glow")) putBoolean(CustomizePrefs.KEY_ACCENT_GLOW, o.optBoolean("accent_glow", false))
            if (o.has("liquid_glass")) putBoolean(CustomizePrefs.KEY_LIQUID_GLASS, o.optBoolean("liquid_glass", true))
            if (o.has("popup_blur")) putBoolean(CustomizePrefs.KEY_POPUP_BLUR, o.optBoolean("popup_blur", true))
            if (o.has("yt_radio")) putBoolean(CustomizePrefs.KEY_YT_RADIO, o.optBoolean("yt_radio", true))
            if (o.has("music_crossfade")) putBoolean(CustomizePrefs.KEY_MUSIC_CROSSFADE, o.optBoolean("music_crossfade", true))
            if (o.has("music_crossfade_ms")) putInt(CustomizePrefs.KEY_MUSIC_CROSSFADE_MS, o.optInt("music_crossfade_ms", 5000))
            if (o.has("music_background")) putBoolean(CustomizePrefs.KEY_MUSIC_BACKGROUND, o.optBoolean("music_background", true))
            if (o.has("transition_style")) putString(CustomizePrefs.KEY_TRANSITION_STYLE, o.optString("transition_style"))
            if (o.has("transition_speed")) putFloat(CustomizePrefs.KEY_TRANSITION_SPEED, o.optDouble("transition_speed", 1.0).toFloat())
            if (o.has("bg_effect")) putString(CustomizePrefs.KEY_BG_EFFECT, o.optString("bg_effect"))
            if (o.has("bg_effect_intensity")) putFloat(CustomizePrefs.KEY_BG_EFFECT_INTENSITY, o.optDouble("bg_effect_intensity", 0.6).toFloat())
            if (o.has("motion_blur_enabled")) putBoolean(CustomizePrefs.KEY_MOTION_BLUR_ENABLED, o.optBoolean("motion_blur_enabled", false))
            if (o.has("motion_blur_intensity")) putInt(CustomizePrefs.KEY_MOTION_BLUR_INTENSITY, o.optInt("motion_blur_intensity", 60).coerceIn(0, 100))
            if (o.has("motion_blur_direction")) putString(CustomizePrefs.KEY_MOTION_BLUR_DIRECTION, o.optString("motion_blur_direction"))
            if (o.has("motion_blur_transitions")) putBoolean(CustomizePrefs.KEY_MOTION_BLUR_TRANSITIONS, o.optBoolean("motion_blur_transitions", true))
            if (o.has("motion_blur_nav")) putBoolean(CustomizePrefs.KEY_MOTION_BLUR_NAV, o.optBoolean("motion_blur_nav", true))
            if (o.has("motion_blur_popups")) putBoolean(CustomizePrefs.KEY_MOTION_BLUR_POPUPS, o.optBoolean("motion_blur_popups", true))
            if (o.has("motion_blur_scroll")) putBoolean(CustomizePrefs.KEY_MOTION_BLUR_SCROLL, o.optBoolean("motion_blur_scroll", true))
            if (o.has("motion_blur_battery_guard")) putBoolean(CustomizePrefs.KEY_MOTION_BLUR_BATTERY_GUARD, o.optBoolean("motion_blur_battery_guard", true))
            if (o.has("motion_blur_shutter")) putInt(CustomizePrefs.KEY_MOTION_BLUR_SHUTTER, o.optInt("motion_blur_shutter", 55).coerceIn(0, 100))
            if (o.has("motion_blur_samples")) putInt(CustomizePrefs.KEY_MOTION_BLUR_SAMPLES, o.optInt("motion_blur_samples", 13).coerceIn(5, 25))
            if (o.has("motion_blur_edge_focus")) putBoolean(CustomizePrefs.KEY_MOTION_BLUR_EDGE_FOCUS, o.optBoolean("motion_blur_edge_focus", true))
            if (o.has("motion_blur_edge_amount")) putInt(CustomizePrefs.KEY_MOTION_BLUR_EDGE_AMOUNT, o.optInt("motion_blur_edge_amount", 55).coerceIn(0, 100))
            if (o.has("motion_blur_sensitivity")) putInt(CustomizePrefs.KEY_MOTION_BLUR_SENSITIVITY, o.optInt("motion_blur_sensitivity", 55).coerceIn(0, 100))
            o.optJSONObject("music_titles")?.let { titles ->
                // Keep titles only for tracks whose files exist locally.
                val kept = org.json.JSONObject()
                titles.keys().forEach { name ->
                    if (File(CustomizePrefs.musicDir(context), name).exists()) {
                        kept.put(name, titles.optString(name))
                    }
                }
                putString(CustomizePrefs.KEY_MUSIC_TITLES, kept.toString())
            }
        }
        val preset = o.optString("launcher_preset", "AmbaSU")
        val icon = runCatching { IconChoice.valueOf(o.optString("icon_choice", IconChoice.PERSON.name)) }
            .getOrDefault(IconChoice.PERSON)
        applyLauncherAlias(context, preset, icon)
        CustomizeRuntime.init(context)
        CustomizeRuntime.fontVersion++
        true
    }.getOrDefault(false)
}

@Composable
fun ProfileSection() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackBarHost = LocalSnackbarHost.current

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(buildProfileJson(context).toByteArray())
                        } ?: error("no output stream")
                        true
                    }.getOrDefault(false)
                }
                snackBarHost.showSnackbar(context.getString(if (ok) R.string.ambasu_profile_exported else R.string.ambasu_profile_export_failed))
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        val text = context.contentResolver.openInputStream(uri)?.use {
                            it.readBytes().decodeToString()
                        } ?: return@runCatching false
                        applyProfileJson(context, text)
                    }.getOrDefault(false)
                }
                snackBarHost.showSnackbar(context.getString(if (ok) R.string.ambasu_profile_imported else R.string.ambasu_profile_import_failed))
            }
        }
    }

    ArrowPreference(
        title = stringResource(R.string.ambasu_profile_export),
        summary = stringResource(R.string.ambasu_profile_export_summary),
        startAction = { Icon(Icons.Filled.FileUpload, stringResource(R.string.ambasu_profile_export_action)) },
        onClick = { exportLauncher.launch("ambasu-profile.json") }
    )
    ArrowPreference(
        title = stringResource(R.string.ambasu_profile_import),
        summary = stringResource(R.string.ambasu_profile_import_summary),
        startAction = { Icon(Icons.Filled.FileDownload, stringResource(R.string.ambasu_profile_import_action)) },
        onClick = { importLauncher.launch(arrayOf("application/json")) }
    )
}
