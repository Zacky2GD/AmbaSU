package com.rifsxd.ksunext.ui.theme

import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography as MaterialTypography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import com.rifsxd.ksunext.ui.customize.CustomizeRuntime
import com.rifsxd.ksunext.ui.customize.ThemeColorMode
import com.rifsxd.ksunext.ui.customize.WallpaperKind
import com.rifsxd.ksunext.ui.customize.loadCustomFontFamily
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.Colors
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.TextStyles
import top.yukonga.miuix.kmp.theme.ThemeController
import top.yukonga.miuix.kmp.theme.defaultTextStyles
import top.yukonga.miuix.kmp.theme.darkColorScheme as miuixDarkColorScheme
import top.yukonga.miuix.kmp.theme.lightColorScheme as miuixLightColorScheme

fun Color.blend(other: Color, ratio: Float): Color {
    val inverse = 1f - ratio
    return Color(
        red = red * inverse + other.red * ratio,
        green = green * inverse + other.green * ratio,
        blue = blue * inverse + other.blue * ratio,
        alpha = alpha
    )
}

/** Official KernelSU approach: true-black background/surface, cards keep their dark grey. */
private fun Colors.withPureBlackBackground(): Colors = copy(
    background = Color.Black,
    surface = Color.Black,
)

/**
 * When a custom wallpaper is active, make the window background transparent
 * and the card surfaces slightly translucent so the wallpaper shows through.
 */
private fun Colors.withWallpaperTransparency(): Colors = copy(
    background = Color.Transparent,
    surface = Color.Transparent,
    surfaceContainer = surfaceContainer.copy(alpha = 0.88f),
    surfaceContainerHigh = surfaceContainerHigh.copy(alpha = 0.92f),
    surfaceContainerHighest = surfaceContainerHighest.copy(alpha = 0.94f),
    surfaceVariant = surfaceVariant.copy(alpha = 0.85f),
)

/**
 * Maps the active Miuix palette onto a Material3 scheme for any not-yet-converted M3 leftovers.
 * AmbaSU4: surface/background alphas are forced opaque here. The Miuix scheme
 * goes transparent under a custom wallpaper, but M3 surfaces back third-party
 * window sheets (maxkeppeler ListDialog/InputDialog) and M3 dialogs, which
 * would otherwise render see-through over the wallpaper.
 */
private fun Colors.toMaterialColorScheme(dark: Boolean): ColorScheme {
    val base = if (dark) darkColorScheme() else lightColorScheme()
    // Transparent (wallpaper mode) has no usable RGB; borrow the container
    // RGB, which keeps its color under the alpha reduction.
    val opaqueSurface = if (surface.alpha < 1f) surfaceContainerHigh.copy(alpha = 1f) else surface
    val opaqueBackground = if (background.alpha < 1f) surfaceContainerHigh.copy(alpha = 1f) else background
    return base.copy(
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = primaryContainer,
        onPrimaryContainer = onPrimaryContainer,
        inversePrimary = primaryVariant,
        secondary = secondary,
        onSecondary = onSecondary,
        secondaryContainer = secondaryContainer,
        onSecondaryContainer = onSecondaryContainer,
        tertiary = tertiaryContainer,
        onTertiary = onTertiaryContainer,
        tertiaryContainer = tertiaryContainerVariant,
        onTertiaryContainer = onTertiaryContainer,
        background = opaqueBackground,
        onBackground = onBackground,
        surface = opaqueSurface,
        onSurface = onSurface,
        surfaceVariant = surfaceVariant.copy(alpha = 1f),
        onSurfaceVariant = onSurfaceVariantSummary,
        surfaceTint = primary,
        inverseSurface = onSurface,
        inverseOnSurface = opaqueSurface,
        error = error,
        onError = onError,
        errorContainer = errorContainer,
        onErrorContainer = onErrorContainer,
        outline = outline,
        outlineVariant = dividerLine,
        scrim = windowDimming,
        surfaceBright = surfaceContainerHighest.copy(alpha = 1f),
        surfaceDim = surfaceVariant.copy(alpha = 1f),
        surfaceContainer = surfaceContainer.copy(alpha = 1f),
        surfaceContainerHigh = surfaceContainerHigh.copy(alpha = 1f),
        surfaceContainerHighest = surfaceContainerHighest.copy(alpha = 1f),
        surfaceContainerLow = surfaceContainer.copy(alpha = 1f),
        surfaceContainerLowest = surfaceContainer.copy(alpha = 1f),
    )
}

private fun TextStyles.withFontFamily(fontFamily: FontFamily): TextStyles {
    fun TextStyle.f() = copy(fontFamily = fontFamily)
    return TextStyles(
        main = main.f(),
        paragraph = paragraph.f(),
        body1 = body1.f(),
        body2 = body2.f(),
        button = button.f(),
        footnote1 = footnote1.f(),
        footnote2 = footnote2.f(),
        headline1 = headline1.f(),
        headline2 = headline2.f(),
        subtitle = subtitle.f(),
        title1 = title1.f(),
        title2 = title2.f(),
        title3 = title3.f(),
        title4 = title4.f(),
    )
}

private fun MaterialTypography.withFontFamily(fontFamily: FontFamily): MaterialTypography {
    fun TextStyle.f() = copy(fontFamily = fontFamily)
    return MaterialTypography(
        displayLarge = displayLarge.f(),
        displayMedium = displayMedium.f(),
        displaySmall = displaySmall.f(),
        headlineLarge = headlineLarge.f(),
        headlineMedium = headlineMedium.f(),
        headlineSmall = headlineSmall.f(),
        titleLarge = titleLarge.f(),
        titleMedium = titleMedium.f(),
        titleSmall = titleSmall.f(),
        bodyLarge = bodyLarge.f(),
        bodyMedium = bodyMedium.f(),
        bodySmall = bodySmall.f(),
        labelLarge = labelLarge.f(),
        labelMedium = labelMedium.f(),
        labelSmall = labelSmall.f(),
    )
}

@Composable
fun KernelSUTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    amoledMode: Boolean = false,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current

    // AmbaSU customization runtime state (persisted in CustomizePrefs)
    val themeColorMode = CustomizeRuntime.themeColorMode
    val themeSeed = CustomizeRuntime.themeSeed
    val wallpaperActive = CustomizeRuntime.wallpaperKind != WallpaperKind.NONE
    val fontVersion = CustomizeRuntime.fontVersion

    // Dark-mode choice (System / Light / Dark / Schedule); tick each minute
    // so schedule boundaries apply without an activity restart.
    var scheduleTick by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(60_000)
            scheduleTick++
        }
    }
    val effectiveDark = remember(
        darkTheme, CustomizeRuntime.darkModeChoice,
        CustomizeRuntime.darkStartHour, CustomizeRuntime.darkEndHour, scheduleTick
    ) { CustomizeRuntime.effectiveDark(darkTheme) }

    val controller = remember(effectiveDark, dynamicColor, amoledMode, themeColorMode, themeSeed) {
        ThemeController(
            colorSchemeMode = when (themeColorMode) {
                ThemeColorMode.DEFAULT -> ColorSchemeMode.System
                ThemeColorMode.DYNAMIC -> ColorSchemeMode.MonetSystem
                ThemeColorMode.CUSTOM, ThemeColorMode.WALLPAPER -> ColorSchemeMode.MonetSystem
            },
            lightColors = miuixLightColorScheme(),
            darkColors = if (amoledMode) miuixDarkColorScheme().withPureBlackBackground() else miuixDarkColorScheme(),
            keyColor = when (themeColorMode) {
                ThemeColorMode.CUSTOM, ThemeColorMode.WALLPAPER -> themeSeed
                else -> null
            },
            isDark = effectiveDark,
        )
    }

    SystemBarStyle(darkMode = effectiveDark)

    // Resolve concrete colors so wallpaper transparency can be applied on top
    // of whatever the controller generated (fixed, Monet system, or key-seeded).
    val resolvedColors = controller.currentColors()
    val colors = remember(resolvedColors, wallpaperActive, amoledMode, effectiveDark) {
        var c = resolvedColors
        if (amoledMode && effectiveDark) c = c.withPureBlackBackground()
        if (wallpaperActive) c = c.withWallpaperTransparency()
        c
    }

    val customFont = remember(fontVersion) { loadCustomFontFamily(context) }
    val textStyles = remember(customFont) {
        val base = defaultTextStyles()
        if (customFont != null) base.withFontFamily(customFont) else base
    }
    val materialTypography = remember(customFont) {
        if (customFont != null) Typography.withFontFamily(customFont) else Typography
    }

    MiuixTheme(colors = colors, textStyles = textStyles) {
        val materialScheme = remember(colors, effectiveDark) {
            colors.toMaterialColorScheme(effectiveDark)
        }
        MaterialTheme(
            colorScheme = materialScheme,
            typography = materialTypography,
            content = content
        )
    }
}

@Composable
private fun SystemBarStyle(
    darkMode: Boolean,
    statusBarScrim: Color = Color.Transparent,
    navigationBarScrim: Color = Color.Transparent,
) {
    val context = LocalContext.current
    val activity = context as ComponentActivity

    SideEffect {
        activity.enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(
                statusBarScrim.toArgb(),
                statusBarScrim.toArgb(),
            ) { darkMode },
            navigationBarStyle = when {
                darkMode -> SystemBarStyle.dark(
                    navigationBarScrim.toArgb()
                )

                else -> SystemBarStyle.light(
                    navigationBarScrim.toArgb(),
                    navigationBarScrim.toArgb(),
                )
            }
        )
    }
}
