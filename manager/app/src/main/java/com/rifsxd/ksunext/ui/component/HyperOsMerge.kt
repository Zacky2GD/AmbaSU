package com.rifsxd.ksunext.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rifsxd.ksunext.ui.customize.ambaGlassPress
import com.rifsxd.ksunext.ui.theme.ThemeVariant
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * AmbaSU26 theme-variant components (file kept under its v23 name so
 * call sites stay stable).
 *
 * LSPosed variant: the LSPosed manager's component language — flat
 * tonal cards (~20dp), tonal icon chips on list rows, M3 segmented
 * pills, small primary section labels. No glass rim on cards (the
 * reference keeps glass on nav/menus/popups).
 *
 * V22 variant: the AmbaSU22 look — plain Miuix cards, plain row
 * icons, title4 section headers.
 */

/** Accent brush for key controls (mini-player progress). */
@Composable
fun hyperOsAccentBrush(): Brush {
    val scheme = MiuixTheme.colorScheme
    return if (ThemeVariant.isV22) {
        // v22 mini-player progress was a solid onBackground bar.
        Brush.linearGradient(
            colors = listOf(
                scheme.onBackground.copy(alpha = 0.85f),
                scheme.onBackground.copy(alpha = 0.85f),
            )
        )
    } else {
        Brush.linearGradient(colors = listOf(scheme.primary, scheme.primary))
    }
}

/**
 * List-row icon: LSPosed tonal chip (flat primaryContainer rounded
 * square) in the LSPosed variant; plain icon in the v22 variant
 * (v22 SwitchItem rows carried bare icons).
 */
@Composable
fun TonalIconChip(
    icon: ImageVector,
    contentDescription: String? = null,
    modifier: Modifier = Modifier,
) {
    val scheme = MiuixTheme.colorScheme
    if (ThemeVariant.isV22) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            modifier = modifier,
        )
    } else {
        Box(
            modifier = modifier
                .size(36.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(scheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = scheme.onPrimaryContainer,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/**
 * Grouped card. LSPosed variant: flat tonal surface, 20dp corners,
 * hairline edge, no shadow, no glass rim. V22 variant: plain Miuix
 * Card exactly as AmbaSU22 shipped.
 */
@Composable
fun HyperOsCard(
    modifier: Modifier = Modifier,
    color: Color = MiuixTheme.colorScheme.surfaceContainerHigh,
    contentColor: Color = MiuixTheme.colorScheme.onSurface,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (ThemeVariant.isV22) {
        if (onClick != null) {
            Card(
                modifier = modifier,
                colors = CardDefaults.defaultColors(color = color, contentColor = contentColor),
                onClick = onClick,
                content = content,
            )
        } else {
            Card(
                modifier = modifier,
                colors = CardDefaults.defaultColors(color = color, contentColor = contentColor),
                content = content,
            )
        }
        return
    }
    val dark = com.rifsxd.ksunext.ui.customize.CustomizeRuntime.effectiveDark(isSystemInDarkTheme())
    val shape = RoundedCornerShape(20.dp)
    val hairline = if (dark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.05f)
    val cardModifier = modifier.border(0.5.dp, hairline, shape)
    if (onClick != null) {
        Card(
            modifier = cardModifier,
            cornerRadius = 20.dp,
            colors = CardDefaults.defaultColors(color = color, contentColor = contentColor),
            onClick = onClick,
            content = content,
        )
    } else {
        Card(
            modifier = cardModifier,
            cornerRadius = 20.dp,
            colors = CardDefaults.defaultColors(color = color, contentColor = contentColor),
            content = content,
        )
    }
}

/** Section header above a grouped card. */
@Composable
fun HyperOsSectionTitle(text: String, modifier: Modifier = Modifier) {
    if (ThemeVariant.isV22) {
        Text(
            text = text,
            style = MiuixTheme.textStyles.title4,
            color = MiuixTheme.colorScheme.onSurface,
            modifier = modifier.padding(start = 4.dp, top = 18.dp, bottom = 10.dp),
        )
    } else {
        // AmbaSU27: pic-1 section header — title4 (18sp) onSurface,
        // measured from king ngocix's screenshot ("General" 33px cap
        // height -> 18sp at his density/fontScale). Replaces v26's
        // 13sp primary label, which did not match his reference.
        Text(
            text = text,
            style = MiuixTheme.textStyles.title4,
            color = MiuixTheme.colorScheme.onSurface,
            modifier = modifier.padding(start = 4.dp, top = 18.dp, bottom = 10.dp),
        )
    }
}

/**
 * Pill segmented control (mount-mode picker, loading styles,
 * text-size pickers). LSPosed variant: M3 segmented look with a
 * primaryContainer selected pill. V22 variant: solid primary pill.
 */
@Composable
fun HyperOsPillSegmented(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    fontSize: androidx.compose.ui.unit.TextUnit = 13.sp,
) {
    val scheme = MiuixTheme.colorScheme
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(999.dp))
            .background(scheme.surfaceVariant.copy(alpha = 0.55f))
            .padding(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEachIndexed { index, label ->
            androidx.compose.runtime.key(index) {
                HyperOsSegmentItem(
                    label = label,
                    selected = index == selectedIndex,
                    enabled = enabled,
                    fontSize = fontSize,
                    modifier = Modifier.weight(1f),
                    onClick = { onSelect(index) }
                )
            }
        }
    }
}

@Composable
private fun HyperOsSegmentItem(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    fontSize: androidx.compose.ui.unit.TextUnit,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val scheme = MiuixTheme.colorScheme
    var press by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(0f) }
    val selectedBg = if (ThemeVariant.isV22) scheme.primary else scheme.primaryContainer
    val selectedFg = if (ThemeVariant.isV22) scheme.onPrimary else scheme.onPrimaryContainer
    Box(
        modifier = modifier
            .graphicsLayer {
                val s = 1f - 0.04f * press
                scaleX = s
                scaleY = s
            }
            .clip(RoundedCornerShape(999.dp))
            .then(
                if (selected) Modifier.background(selectedBg)
                else if (press > 0.01f) Modifier.background(
                    scheme.primary.copy(alpha = 0.10f * press)
                )
                else Modifier
            )
            .ambaGlassPress { press = it }
            .clickable(enabled = enabled) { onClick() }
            .padding(vertical = 9.dp, horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = fontSize,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = when {
                !enabled -> scheme.onSurface.copy(alpha = 0.38f)
                selected -> selectedFg
                else -> scheme.onSurface.copy(alpha = 0.75f)
            },
            maxLines = 1,
        )
    }
}
