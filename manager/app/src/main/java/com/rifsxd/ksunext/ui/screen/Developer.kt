package com.rifsxd.ksunext.ui.screen
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.SnackbarHost
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.theme.MiuixTheme

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DeveloperMode
import androidx.compose.material.icons.filled.Web
import androidx.compose.material.icons.filled.Coronavirus
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.VisibilityOff
import android.widget.Toast
import top.yukonga.miuix.kmp.preference.ArrowPreference
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.rifsxd.ksunext.ui.LocalNavBarEnabled
import com.rifsxd.ksunext.ui.LocalScrollState
import com.rifsxd.ksunext.ui.rememberScrollConnection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.core.content.edit
import androidx.lifecycle.compose.dropUnlessResumed
import com.ramcosta.composedestinations.annotation.Destination
import com.ramcosta.composedestinations.annotation.RootGraph
import com.ramcosta.composedestinations.navigation.DestinationsNavigator
import com.ramcosta.composedestinations.navigation.EmptyDestinationsNavigator
import com.rifsxd.ksunext.Natives
import com.rifsxd.ksunext.R
import com.rifsxd.ksunext.ksuApp
import com.rifsxd.ksunext.ui.component.SwitchItem
import com.rifsxd.ksunext.ui.util.*

/**
 * @author rifsxd
 * @date 2025/6/15.
 */
@Destination<RootGraph>
@Composable
fun DeveloperScreen(navigator: DestinationsNavigator) {
    val scrollBehavior = MiuixScrollBehavior()
    // Bottom bar scroll tracking
    val bottomBarScrollState = LocalScrollState.current
    val bottomBarScrollConnection = if (bottomBarScrollState != null) {
        rememberScrollConnection(
            isScrollingDown = bottomBarScrollState.isScrollingDown,
            scrollOffset = bottomBarScrollState.scrollOffset,
            previousScrollOffset = bottomBarScrollState.previousScrollOffset,
            threshold = 30f
        )
    } else null
    val snackBarHost = LocalSnackbarHost.current

    val isManager = Natives.isManager
    val ksuVersion = if (isManager) Natives.version else null

    val scrollState = LocalScrollState.current
    val navBarEnabled = LocalNavBarEnabled.current
    val isNavBarHidden = (scrollState?.isScrollingDown?.value ?: false) || (navBarEnabled?.value == false)
    val navBarPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + if (isNavBarHidden) 0.dp else if (com.rifsxd.ksunext.ui.customize.MusicPlayer.hasQueue) 160.dp else 112.dp

    Scaffold(
        topBar = {
            TopBar(
                onBack = dropUnlessResumed { navigator.popBackStack() },
                scrollBehavior = scrollBehavior
            )
        },
        snackbarHost = { SnackbarHost(snackBarHost, modifier = Modifier.padding(bottom = navBarPadding)) },
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
    ) { paddingValues ->

        Column(
            modifier = Modifier
                .padding(paddingValues)
                .let { modifier ->
                    if (bottomBarScrollConnection != null) {
                        modifier
                            .nestedScroll(bottomBarScrollConnection)
                            .nestedScroll(scrollBehavior.nestedScrollConnection)
                    } else {
                        modifier.nestedScroll(scrollBehavior.nestedScrollConnection)
                    }
                }
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(top = 16.dp)
                .padding(bottom = navBarPadding)
        ) {
          Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(vertical = 4.dp)) {
            val context = LocalContext.current
            val scope = rememberCoroutineScope()
            val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

            // --- Developer Options Switch ---
            var developerOptionsEnabled by rememberSaveable {
                mutableStateOf(
                    prefs.getBoolean("enable_developer_options", false)
                )
            }
            if (ksuVersion != null) {
                SwitchItem(
                    icon = Icons.Filled.DeveloperMode,
                    title = stringResource(id = R.string.enable_developer_options),
                    summary = stringResource(id = R.string.enable_developer_options_summary),
                    checked = developerOptionsEnabled
                ) {
                    prefs.edit { putBoolean("enable_developer_options", it) }
                    developerOptionsEnabled = it
                }
            }

            var enableWebDebugging by rememberSaveable {
                mutableStateOf(
                    prefs.getBoolean("enable_web_debugging", false)
                )
            }
            if (ksuVersion != null) {
                SwitchItem(
                    enabled = developerOptionsEnabled,
                    icon = Icons.Filled.Web,
                    title = stringResource(id = R.string.enable_web_debugging),
                    summary = stringResource(id = R.string.enable_web_debugging_summary),
                    checked = enableWebDebugging
                ) {
                    prefs.edit { putBoolean("enable_web_debugging", it) }
                    enableWebDebugging = it
                }
            }

            var softRebootAfterModuleFlash by rememberSaveable {
                mutableStateOf(prefs.getBoolean("soft_reboot_after_module_flash", false))
            }
            if (ksuVersion != null) {
                SwitchItem(
                    icon = Icons.Filled.Refresh,
                    title = stringResource(R.string.soft_reboot_after_module_flash),
                    summary = stringResource(R.string.soft_reboot_after_module_flash_summary),
                    checked = softRebootAfterModuleFlash
                ) { checked ->
                    prefs.edit { putBoolean("soft_reboot_after_module_flash", checked) }
                    softRebootAfterModuleFlash = checked
                }
            }

            var isRiskEnabled by rememberSaveable {
                mutableStateOf(getRiskStatus() == true)
            }

            SwitchItem(
                icon = Icons.Filled.Coronavirus,
                title = stringResource(R.string.enable_risk),
                summary = stringResource(R.string.enable_risk_summary),
                checked = isRiskEnabled
            ) { checked ->
                if (setRisk(checked)) {
                    isRiskEnabled = getRiskStatus() == true
                }
            }
            }
          }

          Spacer(Modifier.height(16.dp))

          // AmbaSU40: hidden developer extras (welcome tour replay,
          // conclusion preview, motion blur). Motion blur lives here now;
          // its settings state is unchanged.
          Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(vertical = 4.dp)) {
                val devContext = LocalContext.current
                ArrowPreference(
                    title = stringResource(R.string.ambasu_dev_welcome_tour),
                    summary = stringResource(R.string.ambasu_dev_welcome_tour_summary),
                    startAction = { com.rifsxd.ksunext.ui.component.TonalIconChip(Icons.Filled.PlayArrow, null) },
                    onClick = { com.rifsxd.ksunext.ui.customize.OnboardingState.show = true }
                )
                ArrowPreference(
                    title = stringResource(R.string.ambasu_dev_preview_conclusion),
                    summary = stringResource(R.string.ambasu_dev_preview_conclusion_summary),
                    startAction = { com.rifsxd.ksunext.ui.component.TonalIconChip(Icons.Filled.DeveloperMode, null) },
                    onClick = { ConclusionState.openPreview() }
                )
                com.rifsxd.ksunext.ui.customize.MotionBlurSection()
                ArrowPreference(
                    title = stringResource(R.string.ambasu_dev_hide),
                    summary = stringResource(R.string.ambasu_dev_hide_summary),
                    startAction = { com.rifsxd.ksunext.ui.component.TonalIconChip(Icons.Filled.VisibilityOff, null) },
                    onClick = {
                        devContext.getSharedPreferences("settings", Context.MODE_PRIVATE)
                            .edit { putBoolean("amba_dev_menu_unlocked", false) }
                        Toast.makeText(devContext, R.string.ambasu_dev_locked, Toast.LENGTH_SHORT).show()
                        navigator.popBackStack()
                    }
                )
            }
          }
        }
    }
}

@Composable
private fun TopBar(
    onBack: () -> Unit = {},
    scrollBehavior: ScrollBehavior? = null
) {
    TopAppBar(
        title = stringResource(R.string.developer),
        largeTitle = stringResource(R.string.developer),
        navigationIcon = {
            IconButton(
                onClick = onBack
            ) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null) }
        },
        scrollBehavior = scrollBehavior
    )
}

@Preview
@Composable
private fun DeveloperPreview() {
    DeveloperScreen(EmptyDestinationsNavigator)
}
