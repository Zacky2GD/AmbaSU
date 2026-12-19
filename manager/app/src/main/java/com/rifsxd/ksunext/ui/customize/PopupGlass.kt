package com.rifsxd.ksunext.ui.customize

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BlurOn
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.rifsxd.ksunext.R
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import com.rifsxd.ksunext.ui.component.SwitchItem
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.blur
import top.yukonga.miuix.kmp.blur.drawBackdrop
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.glass.glassPanel
import top.yukonga.miuix.kmp.layout.DialogMotion
import top.yukonga.miuix.kmp.layout.SheetMotion
import top.yukonga.miuix.kmp.material.GlassShape
import top.yukonga.miuix.kmp.overlay.OverlayBottomSheet
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.overlay.OverlayListPopup
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.basic.PopupPositionProvider

/**
 * Glass treatment for every popup surface (sheets, dialogs, list popups).
 *
 * AmbaSU3 bug: the music library sheet rendered with NO background. Root
 * cause: with a custom wallpaper active the theme makes `background` and
 * `surface` fully transparent, and Miuix's sheet/dialog defaults resolve
 * their fill from exactly those colors — so every Window* popup became
 * see-through text over the screen behind it.
 *
 * Fix: all popup surfaces go through the wrappers below. They render as
 * in-activity overlays (not separate windows) so they can sample the
 * shared [LocalAmbaBackdrop] for a true backdrop blur with the same
 * frosted/liquid glass material as the nav bar. When popup blur is off
 * (or no backdrop is available, e.g. previews), they fall back to an
 * opaque-enough tinted fill + border so content is always readable.
 */

/** Shared backdrop recorded by MainActivity (wallpaper + screens). */
val LocalAmbaBackdrop = compositionLocalOf<Backdrop?> { null }

/**
 * AmbaSU10 (pic7): counts open glass popups so MainActivity can render a
 * full-screen backdrop-blur + dim scrim behind them — the background
 * auto-blurs while the popup itself stays frosted and sharp.
 */
object PopupScrimState {
    var openCount by mutableStateOf(0)
}

@Composable
private fun TrackPopupScrim(show: Boolean) {
    androidx.compose.runtime.DisposableEffect(show) {
        if (show) {
            PopupScrimState.openCount++
            onDispose { PopupScrimState.openCount-- }
        } else {
            onDispose { }
        }
    }
}

/** Full-screen blurred scrim shown while any glass popup is open. */
@Composable
fun AmbaPopupScrim() {
    if (PopupScrimState.openCount <= 0) return
    val backdrop = LocalAmbaBackdrop.current
    val blurOn = CustomizeRuntime.popupBlur
    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (backdrop != null && blurOn) {
                    Modifier.top_yukonga_drawBackdrop(backdrop)
                } else {
                    Modifier
                }
            )
            .background(Color.Black.copy(alpha = 0.18f))
    )
}

private fun Modifier.top_yukonga_drawBackdrop(backdrop: Backdrop): Modifier =
    this.then(
        drawBackdrop(
            backdrop = backdrop,
            shape = { RectangleShape },
            effects = { blur(22f) }
        )
    )

/**
 * Readable popup fill that never inherits the wallpaper transparency:
 * the scheme's container RGB with a forced alpha (liquid = more glassy,
 * frosted = near-opaque).
 */
@Composable
fun ambaPopupBackgroundColor(): Color {
    val scheme = MiuixTheme.colorScheme
    val liquid = CustomizeRuntime.liquidGlass
    val base = scheme.surfaceContainerHigh
    return base.copy(alpha = if (liquid) 0.90f else 0.97f)
}

/**
 * AmbaSU5: neutral fill painted OVER the popup glass blur so sheet/dialog
 * content stays fully readable and background text cannot bleed through.
 * Dark theme gets a #1C1C1E wash (never white), light theme a white wash;
 * liquid keeps more of the blur visible than frosted. Nav bar and
 * now-playing strip do NOT use this — they stay more transparent.
 */
fun ambaPopupFillOverlay(dark: Boolean, liquid: Boolean): Color =
    if (dark) Color(0xFF1C1C1E).copy(alpha = if (liquid) 0.55f else 0.68f)
    else Color.White.copy(alpha = if (liquid) 0.55f else 0.68f)

/** Scrim dim behind sheets/dialogs so the screen behind recedes. */
val AmbaPopupDimColor: Color = Color.Black.copy(alpha = 0.45f)

private data class PopupGlassParams(
    val backdrop: Backdrop?,
    val dark: Boolean,
    val liquid: Boolean,
    val seed: Color,
    val enabled: Boolean,
)

@Composable
private fun rememberPopupGlassParams(): PopupGlassParams {
    val backdrop = LocalAmbaBackdrop.current
    val dark = CustomizeRuntime.effectiveDark(isSystemInDarkTheme())
    val liquid = CustomizeRuntime.liquidGlass
    val seed = CustomizeRuntime.themeSeed ?: MiuixTheme.colorScheme.primary
    return PopupGlassParams(
        backdrop = backdrop,
        dark = dark,
        liquid = liquid,
        seed = seed,
        enabled = CustomizeRuntime.popupBlur && backdrop != null,
    )
}

private fun Modifier.ambaGlassSurface(
    params: PopupGlassParams,
    shape: GlassShape,
    tint: Color,
    withStroke: Boolean = true,
): Modifier {
    if (!params.enabled) {
        val edge = if (params.dark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.10f)
        return this
            .clip(shape)
            .background(tint)
            .border(0.5.dp, edge, shape)
    }
    val edge = if (params.dark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.10f)
    return glassPanel(
        backdrop = params.backdrop,
        shape = shape,
        style = ambaGlassStyle(params.dark, params.liquid),
        alpha = if (params.liquid) 0.85f else 0.97f,
        material = ambaGlassMaterial(params.dark, params.liquid, params.seed),
        stroke = if (withStroke) ambaGlassStroke(params.dark, params.liquid) else null,
        // Devices without runtime-shader support (pre-API 33) get the
        // tinted fill instead of a transparent clip.
        fallback = Modifier.clip(shape).background(tint),
    )
        // AmbaSU5: neutral fill over the blur. AmbaSU4 sheets let
        // background text bleed through the glass; this wash keeps sheet
        // content fully readable while blurred shapes still show softly.
        .background(ambaPopupFillOverlay(params.dark, params.liquid))
        .border(0.5.dp, edge, shape)
}

/**
 * Bottom sheet with a guaranteed readable background: glass backdrop blur
 * when popup blur is on, tinted fill otherwise. Drop-in replacement for
 * WindowBottomSheet(show/title/onDismissRequest) call sites.
 */
@Composable
fun AmbaGlassSheet(
    show: Boolean,
    title: String? = null,
    onDismissRequest: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    TrackPopupScrim(show)
    val params = rememberPopupGlassParams()
    val tint = ambaPopupBackgroundColor()
    OverlayBottomSheet(
        show = show,
        title = title,
        backgroundColor = tint,
        enableWindowDim = true,
        dimColor = AmbaPopupDimColor,
        onDismissRequest = onDismissRequest,
        motion = if (params.liquid) SheetMotion.Glass else SheetMotion.Default,
        surface = {
            val shape = GlassShape(
                CornerSize(cornerRadius),
                CornerSize(cornerRadius),
                CornerSize(0.dp),
                CornerSize(0.dp),
            )
            // The overscroll fill must not draw an edge stroke.
            Modifier.ambaGlassSurface(params, shape, tint, withStroke = !isOverscroll)
        },
        content = content,
    )
}

/**
 * Dialog with the same glass/tint treatment. Drop-in replacement for
 * WindowDialog(show/title/onDismissRequest) call sites.
 */
@Composable
fun AmbaGlassDialog(
    show: Boolean,
    title: String? = null,
    onDismissRequest: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    TrackPopupScrim(show)
    val params = rememberPopupGlassParams()
    val tint = ambaPopupBackgroundColor()
    OverlayDialog(
        show = show,
        title = title,
        backgroundColor = tint,
        enableWindowDim = true,
        dimColor = AmbaPopupDimColor,
        onDismissRequest = onDismissRequest,
        motion = if (params.liquid) DialogMotion.Glass else DialogMotion.Default,
        surface = {
            val shape = GlassShape(
                CornerSize(cornerRadius),
                CornerSize(cornerRadius),
                CornerSize(cornerRadius),
                CornerSize(cornerRadius),
            )
            Modifier.ambaGlassSurface(params, shape, tint)
        },
        content = content,
    )
}

/**
 * List popup (dropdown menus) with glass/tint treatment. The Miuix popup
 * container paints its own surfaceContainer fill behind the content; the
 * glass box wraps the content so the backdrop blur paints over that fill
 * and the menu reads as frosted/liquid glass. Drop-in replacement for
 * WindowListPopup / OverlayListPopup call sites.
 */
@Composable
fun AmbaGlassListPopup(
    show: Boolean,
    alignment: PopupPositionProvider.Align = PopupPositionProvider.Align.Start,
    onDismissRequest: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    TrackPopupScrim(show)
    val params = rememberPopupGlassParams()
    val tint = ambaPopupBackgroundColor()
    OverlayListPopup(
        show = show,
        alignment = alignment,
        onDismissRequest = onDismissRequest,
    ) {
        val shape = remember {
            GlassShape(
                CornerSize(22.dp),
                CornerSize(22.dp),
                CornerSize(22.dp),
                CornerSize(22.dp),
            )
        }
        Box(modifier = Modifier.ambaGlassSurface(params, shape, tint)) {
            content()
        }
    }
}

/**
 * Icon dropdown menu with glass/tint treatment. Drop-in replacement for
 * WindowIconDropdownMenu(entry, collapseOnSelection) { icon } call sites:
 * same entry model, but the popup renders through [AmbaGlassListPopup] so
 * it gets the backdrop blur instead of the window popup's flat fill.
 */
@Composable
fun AmbaGlassIconDropdownMenu(
    entry: top.yukonga.miuix.kmp.basic.DropdownEntry,
    collapseOnSelection: Boolean = true,
    content: @Composable () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        top.yukonga.miuix.kmp.basic.IconButton(onClick = { expanded = true }) {
            content()
        }
        AmbaGlassListPopup(
            show = expanded,
            alignment = PopupPositionProvider.Align.End,
            onDismissRequest = { expanded = false },
        ) {
            top.yukonga.miuix.kmp.basic.ListPopupColumn {
                entry.items.forEachIndexed { index, item ->
                    top.yukonga.miuix.kmp.basic.DropdownImpl(
                        item = item,
                        optionSize = entry.items.size,
                        isSelected = item.selected,
                        index = index,
                        onSelectedIndexChange = {
                            item.onClick?.invoke()
                            if (collapseOnSelection) expanded = false
                        },
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Customization UI
// ---------------------------------------------------------------------------

@Composable
fun PopupGlassSection() {
    val context = LocalContext.current
    val prefs = remember { CustomizePrefs.prefs(context) }
    SwitchItem(
        icon = Icons.Filled.BlurOn,
        title = stringResource(R.string.ambasu_blur_popup_menus),
        summary = stringResource(R.string.ambasu_blur_popup_summary),
        checked = CustomizeRuntime.popupBlur
    ) { checked ->
        CustomizeRuntime.popupBlur = checked
        prefs.edit { putBoolean(CustomizePrefs.KEY_POPUP_BLUR, checked) }
    }
}
