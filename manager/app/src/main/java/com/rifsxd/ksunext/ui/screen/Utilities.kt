package com.rifsxd.ksunext.ui.screen

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ramcosta.composedestinations.annotation.Destination
import com.ramcosta.composedestinations.annotation.RootGraph
import com.ramcosta.composedestinations.navigation.DestinationsNavigator
import com.rifsxd.ksunext.R
import com.rifsxd.ksunext.ui.customize.CustomizeRuntime
import com.rifsxd.ksunext.ui.customize.LocalAmbaBackdrop
import com.rifsxd.ksunext.ui.customize.ambaGlassMaterial
import com.rifsxd.ksunext.ui.customize.ambaGlassStroke
import com.rifsxd.ksunext.ui.customize.ambaGlassStyle
import com.rifsxd.ksunext.ui.viewmodel.ModuleViewModel
import top.yukonga.miuix.kmp.basic.Badge
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassNavigationBar
import top.yukonga.miuix.kmp.glass.GlassNavigationItem
import top.yukonga.miuix.kmp.material.GlassShape
import androidx.compose.foundation.shape.CornerSize
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Deep-link target tab: 0 Modules, 1 Superuser, 2 Terminal. */
object UtilitiesState {
    var requestedTab: Int = -1
    /** AmbaSU39: true while the Terminal segment is on screen;
     *  MainActivity hides the bottom nav then (swipe up reveals). */
    var terminalActive by mutableStateOf(false)
    /** AmbaSU39: swipe-up reveal of the bottom nav over Terminal. */
    var navRevealed by mutableStateOf(false)
}

/**
 * AmbaSU38 Utilities tab: Modules + Superuser + Terminal in one
 * bottom-nav destination (king ngocix 2026-12-27). Existing
 * Module/SuperUser screens embedded unchanged.
 *
 * AmbaSU39: top nav moved below the status bar / island (proper
 * insets + margin) and restyled like the bottom navbar — same
 * Miuix GlassNavigationBar glass pill with sliding indicator,
 * icons + labels, module-count badge on Module.
 */
@Destination<RootGraph>
@Composable
fun UtilitiesScreen(navigator: DestinationsNavigator) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(UtilitiesState.requestedTab) {
        if (UtilitiesState.requestedTab in 0..2) {
            tab = UtilitiesState.requestedTab
            UtilitiesState.requestedTab = -1
        }
    }
    // AmbaSU39: publish Terminal visibility for bottom-nav hiding.
    SideEffect { UtilitiesState.terminalActive = tab == 2 }
    DisposableEffect(Unit) {
        onDispose {
            UtilitiesState.terminalActive = false
            UtilitiesState.navRevealed = false
        }
    }

    val moduleViewModel: ModuleViewModel = viewModel()
    val moduleCount = moduleViewModel.moduleList.size
    val scheme = MiuixTheme.colorScheme
    val dark = CustomizeRuntime.effectiveDark(isSystemInDarkTheme())
    val liquid = CustomizeRuntime.liquidGlass
    val seed = CustomizeRuntime.themeSeed ?: scheme.primary
    val material = remember(dark, liquid, seed) { ambaGlassMaterial(dark, liquid, seed) }
    val stroke = remember(dark, liquid) { ambaGlassStroke(dark, liquid) }
    val style = remember(dark, liquid) { ambaGlassStyle(dark, liquid) }
    val barShape = remember {
        GlassShape(CornerSize(32.dp), CornerSize(32.dp), CornerSize(32.dp), CornerSize(32.dp))
    }
    val backdrop = LocalAmbaBackdrop.current

    val labels = listOf(
        stringResource(R.string.module),
        stringResource(R.string.superuser),
        stringResource(R.string.terminal),
    )
    val iconsSelected = listOf(Icons.Filled.Extension, Icons.Filled.Shield, Icons.Filled.Terminal)
    val iconsIdle = listOf(Icons.Outlined.Extension, Icons.Outlined.Shield, Icons.Outlined.Terminal)
    val items = labels.mapIndexed { index, label ->
        GlassNavigationItem(
            icon = if (index == tab) iconsSelected[index] else iconsIdle[index],
            label = label,
            contentDescription = label,
            badge = if (index == 0 && moduleCount > 0) {
                { Badge { Text(moduleCount.toString(), fontSize = 9.sp) } }
            } else null,
        )
    }

    Column(Modifier.fillMaxSize()) {
        // AmbaSU39: clear status bar / dynamic island, then a
        // margin, so the pill never overlaps the clock/island.
        Spacer(Modifier.statusBarsPadding().height(12.dp))
        Box(Modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
            if (backdrop != null) {
                GlassNavigationBar(
                    items = items,
                    selectedIndex = tab,
                    onSelect = { tab = it },
                    backdrop = backdrop,
                    style = style,
                    shape = barShape,
                    alpha = if (liquid) 0.80f else 0.97f,
                    stroke = stroke,
                    height = 64.dp,
                    material = material,
                    indicatorColor = if (liquid) {
                        scheme.primaryContainer.copy(alpha = 0.85f)
                    } else {
                        scheme.primaryContainer
                    },
                    indicatorPressedColor = scheme.primaryContainer,
                    selectedColor = scheme.primary,
                    unselectedColor = scheme.onBackground.copy(alpha = 0.78f),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Box(Modifier.weight(1f)) {
            when (tab) {
                0 -> ModuleScreen(navigator)
                1 -> SuperUserScreen(navigator)
                else -> TerminalContent()
            }
        }
    }
}
