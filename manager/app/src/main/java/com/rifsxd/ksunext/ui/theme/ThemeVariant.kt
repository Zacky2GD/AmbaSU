package com.rifsxd.ksunext.ui.theme

import com.rifsxd.ksunext.BuildConfig

/**
 * AmbaSU26 build-time theme variant (see -PTHEME_VARIANT in
 * app/build.gradle.kts).
 *
 * v25's merged theme (recorded-layer nav lens, whole-host blur morph,
 * 0.85x global fontScale) rendered broken on-device, so v26 ships two
 * clean variants from one tree:
 * - [isLsposed]: theme replaced wholesale with the LSPosed manager
 *   theme (Miuix defaults + compact LSPosed type, flat tonal cards,
 *   floating glass pill nav with a sliding tonal indicator).
 * - [isV22]: the known-good AmbaSU22 visual theme restored (Miuix
 *   defaults, plain cards, library GlassNavigationBar).
 *
 * Functional fixes (crown self-repair, detector, loading fix, picker
 * labels, LSPosed credit) are variant-independent.
 */
object ThemeVariant {
    val isV22: Boolean = BuildConfig.THEME_VARIANT == "v22"
    val isLsposed: Boolean = !isV22

    /** Dex-visible marker, surfaced in About via R.string.ambasu_theme_variant. */
    val marker: String = if (isV22) "ambasu26-theme-v22" else "ambasu26-theme-lsposed"
}
