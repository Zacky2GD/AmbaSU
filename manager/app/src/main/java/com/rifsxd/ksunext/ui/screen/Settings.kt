package com.rifsxd.ksunext.ui.screen
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.DropdownEntry
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.SnackbarHost
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.preference.WindowDropdownPreference
import androidx.compose.material3.ExperimentalMaterial3Api

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.system.OsConstants
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Article
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import com.rifsxd.ksunext.ui.LocalNavBarEnabled
import com.rifsxd.ksunext.ui.LocalScrollState
import com.rifsxd.ksunext.ui.rememberScrollConnection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.core.content.edit
import com.maxkeppeker.sheets.core.models.base.Header
import com.maxkeppeker.sheets.core.models.base.IconSource
import com.maxkeppeker.sheets.core.models.base.rememberUseCaseState
import com.maxkeppeler.sheets.list.ListDialog
import com.maxkeppeler.sheets.list.models.ListOption
import com.maxkeppeler.sheets.list.models.ListSelection
import com.ramcosta.composedestinations.annotation.Destination
import com.ramcosta.composedestinations.annotation.RootGraph
import com.ramcosta.composedestinations.generated.destinations.*
import com.ramcosta.composedestinations.navigation.DestinationsNavigator
import com.ramcosta.composedestinations.navigation.EmptyDestinationsNavigator
import com.rifsxd.ksunext.BuildConfig
import com.rifsxd.ksunext.Natives
import com.rifsxd.ksunext.R
import com.rifsxd.ksunext.ui.component.*
import com.rifsxd.ksunext.ui.util.*
import com.rifsxd.ksunext.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * @author weishu
 * @date 2023/1/1.
 */
@Destination<RootGraph>
@Composable
fun SettingScreen(navigator: DestinationsNavigator) {
    val scrollBehavior = MiuixScrollBehavior()
    val snackBarHost = LocalSnackbarHost.current

    val isManager = Natives.isManager
    val ksuVersion = if (isManager) Natives.version else null

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    val scrollState = LocalScrollState.current
    val navBarEnabled = LocalNavBarEnabled.current
    val isNavBarHidden = (scrollState?.isScrollingDown?.value ?: false) || (navBarEnabled?.value == false)
    val navBarPadding =
        WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + if (isNavBarHidden) 0.dp else if (com.rifsxd.ksunext.ui.customize.MusicPlayer.hasQueue) 160.dp else 112.dp

    val bottomBarScrollState = LocalScrollState.current
    val bottomBarScrollConnection = if (bottomBarScrollState != null) {
        rememberScrollConnection(
            isScrollingDown = bottomBarScrollState.isScrollingDown,
            scrollOffset = bottomBarScrollState.scrollOffset,
            previousScrollOffset = bottomBarScrollState.previousScrollOffset,
            threshold = 30f
        )
    } else null

    val loadingDialog = rememberLoadingDialog()

    var isUnrooted by remember { mutableStateOf(!rootAvailable()) }

    LaunchedEffect(Unit) {
        isUnrooted = !rootAvailable()
    }

    val exportBugreportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/gzip")
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch(Dispatchers.IO) {
            loadingDialog.show()
            context.contentResolver.openOutputStream(uri)?.use { output ->
                val bugReport = if (isUnrooted) getBugreportFileUnrooted(context) else getBugreportFile(context)
                    bugReport.inputStream().use {
                    it.copyTo(output)
                }
            }
            loadingDialog.hide()
            snackBarHost.showSnackbar(context.getString(R.string.log_saved))
        }
    }

    var suCompatStatus by rememberSaveable { mutableStateOf("") }
    var kernelUmountStatus by rememberSaveable { mutableStateOf("") }
    var adbRootStatus by rememberSaveable { mutableStateOf("") }
    var shellSuAdbOnlyStatus by rememberSaveable { mutableStateOf("") }
    var isShellSuAdbOnlyEnabled by rememberSaveable { mutableStateOf(false) }
    var selinuxHideStatus by rememberSaveable { mutableStateOf("") }
    var sulogStatus by rememberSaveable { mutableStateOf("") }
    var isSulogEnabled by rememberSaveable { mutableStateOf(false) }
    var avcSpoofStatus by rememberSaveable { mutableStateOf("") }

    LaunchedEffect(Unit) {
        suCompatStatus = getFeatureStatus("su_compat")
        kernelUmountStatus = getFeatureStatus("kernel_umount")
        sulogStatus = getFeatureStatus("sulog")
        isSulogEnabled = if (sulogStatus == "forced") {
            getFeatureValue("sulog") == 1L
        } else {
            getFeaturePersistValue("sulog") == 1L
        }
        adbRootStatus = getFeatureStatus("adb_root")
        shellSuAdbOnlyStatus = getFeatureStatus("shell_su_adb_only")
        isShellSuAdbOnlyEnabled = if (shellSuAdbOnlyStatus == "forced") {
            getFeatureValue("shell_su_adb_only") == 1L
        } else {
            getFeaturePersistValue("shell_su_adb_only") == 1L
        }

        selinuxHideStatus = getFeatureStatus("selinux_hide")
        avcSpoofStatus = getFeatureStatus("avc_spoof")
    }

    Scaffold(
        topBar = {
            TopBar(scrollBehavior = scrollBehavior, navigator = navigator)
        },
        snackbarHost = { SnackbarHost(snackBarHost, modifier = Modifier.padding(bottom = navBarPadding)) },
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .padding(innerPadding)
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
                .padding(top = 16.dp)
                .padding(bottom = navBarPadding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (ksuVersion != null) {
                KernelFeaturesCard(
                    suCompatStatus = suCompatStatus,
                    kernelUmountStatus = kernelUmountStatus,
                    sulogStatusParam = sulogStatus,
                    isSulogEnabled = isSulogEnabled,
                    onSulogEnabledChange = { isSulogEnabled = it },
                    adbRootStatus = adbRootStatus,
                    shellSuAdbOnlyStatusParam = shellSuAdbOnlyStatus,
                    isShellSuAdbOnlyEnabled = isShellSuAdbOnlyEnabled,
                    onShellSuAdbOnlyEnabledChange = { isShellSuAdbOnlyEnabled = it },
                    selinuxHideStatus = selinuxHideStatus,
                    avcSpoofStatus = avcSpoofStatus,
                    scope = scope
                )
                SecurityCard(
                    navigator = navigator,
                    loadingDialog = loadingDialog
                )
                MountModeCard()
                // AmbaSU29: built-in bootloop protector settings.
                com.rifsxd.ksunext.ui.component.HyperOsCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(vertical = 4.dp)) {
                        ArrowPreference(
                            title = stringResource(R.string.ambasu_protector_title),
                            summary = stringResource(R.string.ambasu_protector_summary),
                            startAction = {
                                com.rifsxd.ksunext.ui.component.TonalIconChip(
                                    Icons.Filled.HealthAndSafety, null
                                )
                            },
                            onClick = { navigator.navigate(BootProtectorScreenDestination) }
                        )
                    }
                }
            }

            AppSettingsCard(
                navigator = navigator,
                prefs = prefs,
                exportBugreportLauncher = exportBugreportLauncher,
                loadingDialog = loadingDialog,
                scope = scope,
                context = context,
                isUnrooted = isUnrooted
            )

            Spacer(Modifier)
        }
    }
}

@Composable
private fun KernelFeaturesCard(
    suCompatStatus: String,
    kernelUmountStatus: String,
    sulogStatusParam: String,
    isSulogEnabled: Boolean,
    onSulogEnabledChange: (Boolean) -> Unit,
    adbRootStatus: String,
    shellSuAdbOnlyStatusParam: String,
    isShellSuAdbOnlyEnabled: Boolean,
    onShellSuAdbOnlyEnabledChange: (Boolean) -> Unit,
    selinuxHideStatus: String,
    avcSpoofStatus: String,
    scope: kotlinx.coroutines.CoroutineScope
) {
    val context = LocalContext.current
    val suCompatSupported = suCompatStatus == "supported"
    val kernelUmountSupported = kernelUmountStatus == "supported"
    val sulogSupported = sulogStatusParam == "supported"
    val adbRootSupported = adbRootStatus == "supported"
    val shellSuAdbOnlySupported = shellSuAdbOnlyStatusParam == "supported"
    val selinuxHideSupported = selinuxHideStatus == "supported"
    val avcSpoofSupported = avcSpoofStatus == "supported"

    com.rifsxd.ksunext.ui.component.HyperOsCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(vertical = 4.dp)
        ) {
            var umountChecked by rememberSaveable {
                mutableStateOf(Natives.isDefaultUmountModules())
            }

            SwitchItem(
                icon = Icons.Filled.FolderDelete,
                title = stringResource(R.string.settings_umount_modules_default),
                summary = stringResource(R.string.settings_umount_modules_default_summary),
                checked = umountChecked,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (Natives.setDefaultUmountModules(it)) {
                    umountChecked = it
                }
            }

            var isSuEnabled by rememberSaveable {
                mutableStateOf(Natives.isSuEnabled())
            }
            val suCompatSummary = when (suCompatStatus) {
                "unsupported" -> stringResource(id = R.string.feature_status_unsupported_summary)
                "managed" -> stringResource(id = R.string.feature_status_managed_summary)
                "forced" -> stringResource(id = R.string.feature_status_forced_summary)
                else -> stringResource(R.string.settings_enable_su_summary)
            }
            SwitchItem(
                icon = Icons.Filled.RemoveModerator,
                title = stringResource(R.string.settings_enable_su),
                summary = suCompatSummary,
                checked = isSuEnabled,
                enabled = suCompatSupported,
                modifier = Modifier.fillMaxWidth(),
            ) { checked ->
                val prefsLocal = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
                if (Natives.setSuEnabled(checked)) {
                    execKsud("feature save", true)
                    prefsLocal.edit { putInt("su_compat_mode", if (checked) 0 else 2) }
                    isSuEnabled = checked
                }
            }

            var isKernelUmountEnabled by rememberSaveable {
                mutableStateOf(Natives.isKernelUmountEnabled())
            }
            val kernelUmountSummary = when (kernelUmountStatus) {
                "unsupported" -> stringResource(id = R.string.feature_status_unsupported_summary)
                "managed" -> stringResource(id = R.string.feature_status_managed_summary)
                "forced" -> stringResource(id = R.string.feature_status_forced_summary)
                else -> stringResource(id = R.string.settings_enable_kernel_umount_summary)
            }
            SwitchItem(
                icon = Icons.Filled.RemoveCircle,
                title = stringResource(id = R.string.settings_enable_kernel_umount),
                summary = kernelUmountSummary,
                checked = isKernelUmountEnabled,
                enabled = kernelUmountSupported,
                modifier = Modifier.fillMaxWidth(),
            ) { checked ->
                val prefsLocal = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
                if (Natives.setKernelUmountEnabled(checked)) {
                    execKsud("feature save", true)
                    prefsLocal.edit { putInt("kernel_umount_mode", if (checked) 0 else 2) }
                    isKernelUmountEnabled = checked
                }
            }

            val sulogSummary = when (sulogStatusParam) {
                "unsupported" -> stringResource(id = R.string.feature_status_unsupported_summary)
                "managed" -> stringResource(id = R.string.feature_status_managed_summary)
                "forced" -> stringResource(id = R.string.feature_status_forced_summary)
                else -> stringResource(id = R.string.settings_sulog_summary)
            }
            SwitchItem(
                icon = Icons.AutoMirrored.Filled.Article,
                title = stringResource(id = R.string.settings_sulog),
                summary = sulogSummary,
                checked = isSulogEnabled,
                enabled = sulogSupported,
                modifier = Modifier.fillMaxWidth(),
            ) { checked ->
                if (execKsud("feature set sulog ${if (checked) 1 else 0}", true)) {
                    execKsud("feature save", true)
                    onSulogEnabledChange(checked)
                }
            }

            var isAdbRootEnabled by rememberSaveable {
                mutableStateOf(Natives.isAdbRootEnabled())
            }
            val adbRootSummary = when (adbRootStatus) {
                "unsupported" -> stringResource(id = R.string.feature_status_unsupported_summary)
                "managed" -> stringResource(id = R.string.feature_status_managed_summary)
                "forced" -> stringResource(id = R.string.feature_status_forced_summary)
                else -> stringResource(id = R.string.settings_adb_root_summary)
            }
            SwitchItem(
                icon = Icons.Filled.Usb,
                title = stringResource(id = R.string.settings_adb_root),
                summary = adbRootSummary,
                checked = isAdbRootEnabled,
                enabled = adbRootSupported,
                modifier = Modifier.fillMaxWidth(),
            ) { checked ->
                val prefsLocal = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
                if (Natives.setAdbRootEnabled(checked)) {
                    execKsud("feature save", true)
                    prefsLocal.edit { putInt("adb_root_mode", if (checked) 0 else 2) }
                    com.topjohnwu.superuser.ShellUtils.fastCmd("setprop ctl.restart adbd")
                    isAdbRootEnabled = checked
                }
            }

            val shellSuAdbOnlySummary = when (shellSuAdbOnlyStatusParam) {
                "unsupported" -> stringResource(id = R.string.feature_status_unsupported_summary)
                "managed" -> stringResource(id = R.string.feature_status_managed_summary)
                "forced" -> stringResource(id = R.string.feature_status_forced_summary)
                else -> stringResource(id = R.string.settings_shell_su_adb_only_summary)
            }
            SwitchItem(
                icon = Icons.Filled.VerifiedUser,
                title = stringResource(id = R.string.settings_shell_su_adb_only),
                summary = shellSuAdbOnlySummary,
                checked = isShellSuAdbOnlyEnabled,
                enabled = shellSuAdbOnlySupported,
                modifier = Modifier.fillMaxWidth(),
            ) { checked ->
                if (execKsud("feature set shell_su_adb_only ${if (checked) 1 else 0}", true)) {
                    execKsud("feature save", true)
                    onShellSuAdbOnlyEnabledChange(checked)
                }
            }

            var isSelinuxHideEnabled by rememberSaveable {
                mutableStateOf(Natives.isSelinuxHideEnabled())
            }
            val selinuxHideSummary = when (selinuxHideStatus) {
                "unsupported" -> stringResource(id = R.string.feature_status_unsupported_summary)
                "managed" -> stringResource(id = R.string.feature_status_managed_summary)
                "forced" -> stringResource(id = R.string.feature_status_forced_summary)
                else -> stringResource(id = R.string.settings_selinux_hide_summary)
            }
            SwitchItem(
                icon = Icons.Filled.Policy,
                title = stringResource(id = R.string.settings_selinux_hide),
                summary = selinuxHideSummary,
                checked = isSelinuxHideEnabled,
                enabled = selinuxHideSupported,
                modifier = Modifier.fillMaxWidth(),
            ) { checked ->
                scope.launch(Dispatchers.IO) {
                    val prefsLocal = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
                    val status = Natives.setSelinuxHideEnabled(checked)
                    execKsud("feature save", true)
                    prefsLocal.edit { putInt("selinux_hide_mode", if (checked) 0 else 2) }
                    isSelinuxHideEnabled = checked
                    when (status) {
                        0 -> {}
                        -OsConstants.EAGAIN -> {
                            withContext(Dispatchers.Main) {
                                Toast.makeText(
                                    context, R.string.settings_selinux_hide_reboot_required,
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }

                        else -> {
                            withContext(Dispatchers.Main) {
                                Toast.makeText(
                                    context, context.getString(R.string.settings_selinux_hide_failed, status),
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    }
                }
            }

            var isAvcSpoofEnabled by rememberSaveable {
                mutableStateOf(Natives.isAvcSpoofEnabled())
            }
            val avcSpoofSummary = when (avcSpoofStatus) {
                "unsupported" -> stringResource(id = R.string.feature_status_unsupported_summary)
                "managed" -> stringResource(id = R.string.feature_status_managed_summary)
                "forced" -> stringResource(id = R.string.feature_status_forced_summary)
                else -> stringResource(id = R.string.settings_enable_avc_spoof_summary)
            }
            SwitchItem(
                icon = Icons.Filled.Shield,
                title = stringResource(id = R.string.settings_enable_avc_spoof),
                summary = avcSpoofSummary,
                checked = isAvcSpoofEnabled,
                enabled = avcSpoofSupported,
                modifier = Modifier.fillMaxWidth(),
            ) { checked ->
                val prefsLocal = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
                if (Natives.setAvcSpoofEnabled(checked)) {
                    execKsud("feature save", true)
                    prefsLocal.edit { putInt("avc_spoof_mode", if (checked) 0 else 2) }
                    isAvcSpoofEnabled = checked
                }
            }
        }
    }
}

@Composable
private fun MountModeCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val modeOptions = remember {
        listOf(
            "overlayfs" to R.string.mount_mode_overlayfs,
            "magic" to R.string.mount_mode_magic,
            "metamodule" to R.string.mount_mode_metamodule
        )
    }
    val modeLabels = modeOptions.map { stringResource(it.second) }
    var mountMode by rememberSaveable { mutableStateOf("") }
    var modeLoaded by remember { mutableStateOf(false) }
    var modeUpdating by remember { mutableStateOf(false) }

    val sizeOptions = remember { listOf(512L, 1024L, 2048L, 4096L, 8192L) }
    val sizeLabels = sizeOptions.map { if (it >= 1024) "${it / 1024} GB" else "$it MB" }
    var overlaySizeMb by rememberSaveable { mutableStateOf(2048L) }

    LaunchedEffect(Unit) {
        mountMode = runCatching { getMountMode() }.getOrDefault("")
        overlaySizeMb = runCatching { getOverlayImgSizeMb() }.getOrNull() ?: 2048L
        modeLoaded = true
    }

    val selectedModeIndex = modeOptions.indexOfFirst { it.first == mountMode }
        .takeIf { it >= 0 } ?: 0
    val selectedSizeIndex = sizeOptions.indexOfFirst { it == overlaySizeMb }
        .takeIf { it >= 0 } ?: 2

    com.rifsxd.ksunext.ui.component.HyperOsCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(vertical = 4.dp)
        ) {
            // AmbaSU23: HyperOS pill segmented mount-mode picker.
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    com.rifsxd.ksunext.ui.component.TonalIconChip(Icons.Filled.Layers, null)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(text = stringResource(R.string.mount_mode_title), fontSize = 16.sp, color = MiuixTheme.colorScheme.onSurface)
                        Text(text = stringResource(R.string.mount_mode_summary), fontSize = 13.sp, color = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.6f))
                    }
                }
                Spacer(Modifier.height(10.dp))
                com.rifsxd.ksunext.ui.component.HyperOsPillSegmented(
                    options = modeLabels,
                    selectedIndex = selectedModeIndex,
                    enabled = modeLoaded && !modeUpdating,
                    onSelect = { index ->
                    val newMode = modeOptions[index].first
                    if (newMode != mountMode) {
                        modeUpdating = true
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) {
                                runCatching { setMountMode(newMode) }.getOrDefault(false)
                            }
                            modeUpdating = false
                            if (ok) {
                                // Read back what ksud persisted so the UI
                                // shows the stored value, not just the tap.
                                mountMode = runCatching { getMountMode() }
                                    .getOrDefault(newMode)
                                    .ifEmpty { newMode }
                                Toast.makeText(
                                    context,
                                    context.getString(R.string.mount_mode_reboot_notice),
                                    Toast.LENGTH_LONG
                                ).show()
                            } else {
                                Toast.makeText(
                                    context,
                                    context.getString(R.string.mount_mode_failed),
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    }
                }
                )
            }

            AnimatedVisibility(visible = mountMode == "overlayfs") {
                WindowDropdownPreference(
                    items = sizeLabels,
                    selectedIndex = selectedSizeIndex,
                    title = stringResource(R.string.mount_mode_overlay_size),
                    summary = stringResource(R.string.mount_mode_overlay_size_summary),
                    startAction = { com.rifsxd.ksunext.ui.component.TonalIconChip(Icons.Filled.Storage, null) },
                    enabled = modeLoaded && !modeUpdating,
                    onSelectedIndexChange = { index ->
                        val newSize = sizeOptions[index]
                        if (newSize != overlaySizeMb) {
                            modeUpdating = true
                            scope.launch {
                                val ok = withContext(Dispatchers.IO) {
                                    runCatching { setOverlayImgSizeMb(newSize) }.getOrDefault(false)
                                }
                                modeUpdating = false
                                if (ok) {
                                    overlaySizeMb = newSize
                                    Toast.makeText(
                                        context,
                                        context.getString(R.string.mount_mode_reboot_notice),
                                        Toast.LENGTH_LONG
                                    ).show()
                                } else {
                                    Toast.makeText(
                                        context,
                                        context.getString(R.string.mount_mode_failed),
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                            }
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun SecurityCard(
    navigator: DestinationsNavigator,
    loadingDialog: LoadingDialogHandle
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isGkiKernel = remember { getKernelVersion().isGKI() }
    var susfsAlreadySupported by remember { mutableStateOf(false) }
    var susfsGuardLkmLoaded by remember { mutableStateOf(false) }
    var susfsLoadInProgress by remember { mutableStateOf(false) }
    var showSusfsLoadSheet by remember { mutableStateOf(false) }
    var autoLoadSusfs by rememberSaveable { mutableStateOf(false) }
    var autoLoadStateLoaded by remember { mutableStateOf(false) }
    var autoLoadUpdating by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        autoLoadSusfs = runCatching { getSusfsAutoLoadEnabled() }.getOrDefault(false)
        autoLoadStateLoaded = true
    }
    LaunchedEffect(isGkiKernel) {
        if (isGkiKernel) {
            val state = withContext(Dispatchers.IO) {
                val supported = runCatching { getSuSFS().trim() == "Supported" }.getOrDefault(false)
                val lkmLoaded = runCatching { isSusfsGuardLkmLoaded() }.getOrDefault(false)
                supported to lkmLoaded
            }
            susfsAlreadySupported = state.first
            susfsGuardLkmLoaded = state.second
        }
    }

    val persistAutoLoad: (Boolean, String?) -> Unit = { enabled, kmi ->
        if (!autoLoadUpdating) {
            autoLoadUpdating = true
            scope.launch {
                val updated = withContext(Dispatchers.IO) {
                    runCatching { setSusfsAutoLoadEnabled(enabled, kmi) }.getOrDefault(false)
                }
                autoLoadUpdating = false
                if (updated) {
                    autoLoadSusfs = enabled
                    Toast.makeText(
                        context,
                        if (enabled) R.string.susfs_auto_load_enabled
                        else R.string.susfs_auto_load_disabled,
                        Toast.LENGTH_SHORT
                    ).show()
                } else {
                    Toast.makeText(context, R.string.susfs_auto_load_failed, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    val selectAutoLoadKmiDialog = rememberSelectKmiDialog { selectedKmi ->
        if (selectedKmi != null) {
            persistAutoLoad(true, selectedKmi)
        }
    }
    val onAutoLoadChanged: (Boolean) -> Unit = { enabled ->
        if (enabled) {
            autoLoadUpdating = true
            scope.launch {
                val detectedKmi = withContext(Dispatchers.IO) {
                    runCatching { getCurrentKmi().trim() }
                        .getOrNull()
                        ?.takeIf { it.matches(Regex("[A-Za-z0-9._-]+")) }
                }
                autoLoadUpdating = false
                if (detectedKmi == null) {
                    showSusfsLoadSheet = false
                    selectAutoLoadKmiDialog.show()
                } else {
                    persistAutoLoad(true, detectedKmi)
                }
            }
        } else {
            persistAutoLoad(false, null)
        }
    }

    val startSusfsLoad: (String?) -> Unit = { selectedKmi ->
        susfsLoadInProgress = true
        scope.launch {
            val loaded = withContext(Dispatchers.IO) {
                runCatching { loadSusfsGuardLkm(selectedKmi) }.getOrDefault(false)
            }
            susfsLoadInProgress = false
            if (loaded) {
                susfsAlreadySupported = true
                susfsGuardLkmLoaded = true
            }
            showSusfsLoadSheet = false
            Toast.makeText(
                context,
                if (loaded) R.string.susfs_load_success else R.string.susfs_load_failed,
                Toast.LENGTH_LONG
            ).show()
        }
    }
    val selectSusfsKmiDialog = rememberSelectKmiDialog { selectedKmi ->
        selectedKmi?.let(startSusfsLoad)
    }
    val unloadSusfs: () -> Unit = {
        if (!susfsLoadInProgress) {
            susfsLoadInProgress = true
            scope.launch {
                val unloaded = withContext(Dispatchers.IO) {
                    runCatching { unloadSusfsGuardLkm() }.getOrDefault(false)
                }
                susfsLoadInProgress = false
                if (unloaded) {
                    susfsGuardLkmLoaded = false
                    susfsAlreadySupported = withContext(Dispatchers.IO) {
                        runCatching { getSuSFS().trim() == "Supported" }.getOrDefault(false)
                    }
                }
                showSusfsLoadSheet = false
                Toast.makeText(
                    context,
                    if (unloaded) R.string.susfs_unload_success else R.string.susfs_unload_failed,
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    com.rifsxd.ksunext.ui.component.HyperOsCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(vertical = 4.dp)
        ) {
            var isSelinuxPermissive by rememberSaveable {
                mutableStateOf(getSelinuxEnforce() == false)
            }

            SwitchItem(
                icon = Icons.Filled.Security,
                title = stringResource(R.string.set_selinux),
                summary = stringResource(R.string.set_selinux_summary),
                checked = isSelinuxPermissive,
                modifier = Modifier.fillMaxWidth(),
            ) { checked ->
                val shouldEnforce = !checked
                if (setSelinuxEnforce(shouldEnforce)) {
                    isSelinuxPermissive = !shouldEnforce
                }
            }

            if (isGkiKernel) {
                ArrowPreference(
                    title = stringResource(R.string.susfs_load_action),
                    summary = stringResource(R.string.susfs_load_summary),
                    startAction = { com.rifsxd.ksunext.ui.component.TonalIconChip(Icons.Filled.Memory, null) },
                    enabled = !susfsLoadInProgress,
                    onClick = { showSusfsLoadSheet = true }
                )
            }

            ArrowPreference(
                title = stringResource(R.string.settings_profile_template),
                summary = stringResource(R.string.settings_profile_template_summary),
                startAction = { com.rifsxd.ksunext.ui.component.TonalIconChip(Icons.Filled.Fence, null) },
                onClick = { navigator.navigate(AppProfileTemplateScreenDestination) }
            )

            ArrowPreference(
                title = stringResource(R.string.backup_restore),
                startAction = { com.rifsxd.ksunext.ui.component.TonalIconChip(Icons.Filled.Backup, null) },
                onClick = { navigator.navigate(BackupRestoreScreenDestination) }
            )

            // AmbaSU40: developer menu hidden by default; unlock by tapping
            // the zynx profile picture in Contributions 10 times.
            if (LocalContext.current.getSharedPreferences("settings", Context.MODE_PRIVATE)
                    .getBoolean("amba_dev_menu_unlocked", false)
            ) {
                ArrowPreference(
                    title = stringResource(R.string.developer),
                    startAction = { com.rifsxd.ksunext.ui.component.TonalIconChip(Icons.Filled.DeveloperBoard, null) },
                    onClick = { navigator.navigate(DeveloperScreenDestination) }
                )
            }

            if (Natives.isLkmMode && !Natives.isLateLoadMode) {
                UninstallItem(
                    navigator = navigator,
                    withLoading = { loadingDialog.withLoading(it) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }

    if (showSusfsLoadSheet) {
        SusfsLoadBottomSheet(
            loading = susfsLoadInProgress,
            susfsAlreadySupported = susfsAlreadySupported,
            autoLoadEnabled = autoLoadSusfs,
            autoLoadUpdating = autoLoadUpdating || !autoLoadStateLoaded,
            onAutoLoadChanged = onAutoLoadChanged,
            onDismiss = { showSusfsLoadSheet = false },
            onLoad = {
                if (susfsLoadInProgress) return@SusfsLoadBottomSheet
                susfsLoadInProgress = true
                scope.launch {
                    val kmi = runCatching { getCurrentKmi().trim() }.getOrDefault("")
                    if (kmi.isBlank()) {
                        susfsLoadInProgress = false
                        selectSusfsKmiDialog.show()
                    } else {
                        startSusfsLoad(null)
                    }
                }
            },
            onUnload = unloadSusfs,
            susfsGuardLkmLoaded = susfsGuardLkmLoaded
        )
    }
}

@Composable
private fun SusfsLoadBottomSheet(
    loading: Boolean,
    susfsAlreadySupported: Boolean,
    autoLoadEnabled: Boolean,
    autoLoadUpdating: Boolean,
    onAutoLoadChanged: (Boolean) -> Unit,
    onDismiss: () -> Unit,
    onLoad: () -> Unit,
    onUnload: () -> Unit,
    susfsGuardLkmLoaded: Boolean
) {
    com.rifsxd.ksunext.ui.customize.AmbaGlassSheet(
        show = true,
        title = stringResource(R.string.susfs_load_action),
        onDismissRequest = onDismiss
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.susfs_load_summary),
                style = MiuixTheme.textStyles.body1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
            )
            SwitchPreference(
                checked = autoLoadEnabled,
                onCheckedChange = onAutoLoadChanged,
                title = stringResource(R.string.susfs_auto_load),
                summary = stringResource(R.string.susfs_auto_load_summary),
                enabled = !autoLoadUpdating
            )
            Button(
                modifier = Modifier
                    .fillMaxWidth()
                    .alpha(if (susfsAlreadySupported && !susfsGuardLkmLoaded) 0.55f else 1f),
                enabled = !loading && (susfsGuardLkmLoaded || !susfsAlreadySupported),
                onClick = if (susfsGuardLkmLoaded) onUnload else onLoad
            ) {
                Text(
                    stringResource(
                        when {
                            loading && susfsGuardLkmLoaded -> R.string.susfs_unload_in_progress
                            loading -> R.string.susfs_load_in_progress
                            susfsGuardLkmLoaded -> R.string.susfs_unload_button
                            susfsAlreadySupported -> R.string.susfs_builtin_loaded
                            else -> R.string.susfs_load_button
                        }
                    )
                )
            }
        }
    }
}

@Composable
private fun AppSettingsCard(
    navigator: DestinationsNavigator,
    prefs: android.content.SharedPreferences,
    exportBugreportLauncher: androidx.activity.result.ActivityResultLauncher<String>,
    loadingDialog: LoadingDialogHandle,
    scope: kotlinx.coroutines.CoroutineScope,
    context: Context,
    isUnrooted: Boolean
) {
    com.rifsxd.ksunext.ui.component.HyperOsCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(vertical = 4.dp)
        ) {
            var checkUpdate by rememberSaveable {
                mutableStateOf(prefs.getBoolean("check_update", true))
            }

            SwitchItem(
                icon = Icons.Filled.Update,
                title = stringResource(R.string.settings_check_update),
                summary = stringResource(R.string.settings_check_update_summary),
                checked = checkUpdate,
                modifier = Modifier.fillMaxWidth(),
            ) {
                prefs.edit { putBoolean("check_update", it) }
                checkUpdate = it
            }

            var requireBiometric by rememberSaveable {
                mutableStateOf(prefs.getBoolean("enable_biometric_lock", false))
            }
            var appLockTimeout by rememberSaveable {
                mutableStateOf(prefs.getLong("app_lock_timeout", 60000L))
            }

            val timeoutOptions = remember {
                listOf(
                    0L to R.string.settings_app_lock_timeout_immediate,
                    60000L to R.string.settings_app_lock_timeout_1m,
                    300000L to R.string.settings_app_lock_timeout_5m
                )
            }

            val timeoutLabels = timeoutOptions.map { stringResource(it.second) }
            val selectedTimeoutIndex = timeoutOptions.indexOfFirst { it.first == appLockTimeout }
                .takeIf { it >= 0 } ?: 1
            val onRequireBiometricChange: (Boolean) -> Unit = { newValue ->
                if (newValue && !(context.getSystemService(Context.KEYGUARD_SERVICE) as android.app.KeyguardManager).isDeviceSecure) {
                    Toast.makeText(context, context.getString(R.string.settings_app_lock_no_credential), Toast.LENGTH_SHORT).show()
                } else {
                    requireBiometric = newValue
                    prefs.edit { putBoolean("enable_biometric_lock", newValue) }
                }
            }

            // AmbaSU10: PIN lock (primary) with optional biometric unlock.
            var pinSet by remember {
                mutableStateOf(com.rifsxd.ksunext.ui.customize.PinLockManager.isPinSet(context))
            }
            var pinBiometric by remember {
                mutableStateOf(com.rifsxd.ksunext.ui.customize.PinLockManager.isBiometricEnabled(context))
            }
            var pinFlow by remember { mutableStateOf<PinFlow?>(null) }
            val pinBiometricAvailable = remember {
                com.rifsxd.ksunext.ui.customize.PinLockManager.biometricAvailable(context)
            }

            SwitchPreference(
                checked = pinSet,
                onCheckedChange = { newValue ->
                    if (newValue) {
                        pinFlow = PinFlow.SET_NEW
                    } else {
                        pinFlow = PinFlow.REMOVE
                    }
                },
                title = stringResource(R.string.ambasu_pin_title),
                summary = stringResource(R.string.ambasu_pin_summary),
                startAction = { com.rifsxd.ksunext.ui.component.TonalIconChip(Icons.Filled.Lock, null) },
                bottomAction = {
                    AnimatedVisibility(visible = pinSet) {
                        Column {
                            ArrowPreference(
                                title = stringResource(R.string.ambasu_pin_change),
                                onClick = { pinFlow = PinFlow.CHANGE_VERIFY }
                            )
                            if (pinBiometricAvailable) {
                                SwitchItem(
                                    icon = Icons.Filled.Lock,
                                    title = stringResource(R.string.ambasu_pin_biometric),
                                    summary = stringResource(R.string.ambasu_pin_biometric_summary),
                                    checked = pinBiometric
                                ) { checked ->
                                    pinBiometric = checked
                                    com.rifsxd.ksunext.ui.customize.PinLockManager
                                        .setBiometricEnabled(context, checked)
                                }
                            }
                            WindowDropdownPreference(
                                items = timeoutLabels,
                                selectedIndex = selectedTimeoutIndex,
                                title = stringResource(R.string.settings_app_lock_timeout),
                                onSelectedIndexChange = { index ->
                                    val time = timeoutOptions[index].first
                                    appLockTimeout = time
                                    prefs.edit { putLong("app_lock_timeout", time) }
                                }
                            )
                        }
                    }
                }
            )

            // Legacy biometric lock stays available until a PIN replaces it.
            if (!pinSet) {
                SwitchPreference(
                    checked = requireBiometric,
                    onCheckedChange = onRequireBiometricChange,
                    title = stringResource(R.string.settings_app_lock),
                    summary = stringResource(R.string.settings_app_lock_summary),
                    startAction = { com.rifsxd.ksunext.ui.component.TonalIconChip(Icons.Filled.Lock, null) },
                    bottomAction = {
                        AnimatedVisibility(visible = requireBiometric) {
                            WindowDropdownPreference(
                                items = timeoutLabels,
                                selectedIndex = selectedTimeoutIndex,
                                title = stringResource(R.string.settings_app_lock_timeout),
                                onSelectedIndexChange = { index ->
                                    val time = timeoutOptions[index].first
                                    appLockTimeout = time
                                    prefs.edit { putLong("app_lock_timeout", time) }
                                }
                            )
                        }
                    }
                )
            }

            pinFlow?.let { flow ->
                PinFlowSheet(
                    flow = flow,
                    onDismiss = { pinFlow = null },
                    onDone = { messageRes ->
                        pinSet = com.rifsxd.ksunext.ui.customize.PinLockManager.isPinSet(context)
                        pinFlow = null
                        Toast.makeText(context, context.getString(messageRes), Toast.LENGTH_SHORT).show()
                    }
                )
            }


            ArrowPreference(
                title = stringResource(R.string.customization),
                startAction = { com.rifsxd.ksunext.ui.component.TonalIconChip(Icons.Filled.Palette, null) },
                onClick = { navigator.navigate(CustomizationScreenDestination) }
            )

            ArrowPreference(
                title = stringResource(R.string.ambasu_music_settings),
                summary = stringResource(R.string.ambasu_music_settings_summary),
                startAction = { com.rifsxd.ksunext.ui.component.TonalIconChip(Icons.Filled.MusicNote, null) },
                onClick = { navigator.navigate(MusicSettingsScreenDestination) }
            )

            ArrowPreference(
                title = stringResource(R.string.ambasu_integrity_title),
                summary = stringResource(R.string.ambasu_integrity_summary),
                startAction = { com.rifsxd.ksunext.ui.component.TonalIconChip(Icons.Filled.VerifiedUser, null) },
                onClick = { navigator.navigate(IntegrityScreenDestination) }
            )

            ArrowPreference(
                title = stringResource(R.string.ambasu_about_title),
                summary = stringResource(R.string.ambasu_about_summary),
                startAction = { com.rifsxd.ksunext.ui.component.TonalIconChip(Icons.Filled.People, null) },
                onClick = { navigator.navigate(ContributorsScreenDestination) }
            )

            ArrowPreference(
                title = stringResource(R.string.ambasu_github_issues_title),
                summary = stringResource(R.string.ambasu_github_issues_summary),
                startAction = { com.rifsxd.ksunext.ui.component.TonalIconChip(Icons.Filled.BugReport, null) },
                onClick = { openAmbaUrl(context, AMBASU_ISSUES_URL) }
            )

            ArrowPreference(
                title = stringResource(R.string.ambasu_telegram_title),
                summary = stringResource(R.string.ambasu_telegram_summary),
                startAction = { com.rifsxd.ksunext.ui.component.TonalIconChip(Icons.Filled.Send, null) },
                onClick = { openAmbaUrl(context, AMBASU_TELEGRAM_URL) }
            )

            var showBottomsheet by remember { mutableStateOf(false) }

            ArrowPreference(
                title = stringResource(
                    if (isUnrooted) R.string.export_log_unrooted else R.string.export_log
                ),
                startAction = { com.rifsxd.ksunext.ui.component.TonalIconChip(Icons.Filled.BugReport, null) },
                onClick = { showBottomsheet = true }
            )

            if (showBottomsheet) {
                ExportLogBottomSheet(
                    onDismiss = { showBottomsheet = false },
                    onSave = {
                        val formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH_mm")
                        val current = LocalDateTime.now().format(formatter)
                        exportBugreportLauncher.launch("KernelSU_Next_bugreport_${current}.tar.gz")
                        showBottomsheet = false
                    },
                    onShare = {
                        scope.launch {
                            val bugreport = loadingDialog.withLoading {
                                withContext(Dispatchers.IO) {
                                    if (isUnrooted) {
                                        getBugreportFileUnrooted(context)
                                    } else {
                                        getBugreportFile(context)
                                    }
                                }
                            }
                            val uri: Uri = FileProvider.getUriForFile(
                                context,
                                "${BuildConfig.APPLICATION_ID}.fileprovider",
                                bugreport
                            )
                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                putExtra(Intent.EXTRA_STREAM, uri)
                                setDataAndType(uri, "application/gzip")
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(
                                Intent.createChooser(shareIntent, context.getString(R.string.send_log))
                            )
                        }
                        showBottomsheet = false
                    }
                )
            }

        }
    }
}

@Composable
private fun ExportLogBottomSheet(
    onDismiss: () -> Unit,
    onSave: () -> Unit,
    onShare: () -> Unit
) {
    com.rifsxd.ksunext.ui.customize.AmbaGlassSheet(
        show = true,
        onDismissRequest = onDismiss
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier.padding(10.dp)
            ) {
                Box {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        IconButton(
                            onClick = onSave,
                            modifier = Modifier.size(56.dp).clip(CircleShape)
                        ) {
                            Icon(Icons.Filled.Save, contentDescription = null)
                        }
                        Text(
                            text = stringResource(id = R.string.save_log),
                            modifier = Modifier.padding(top = 16.dp),
                            textAlign = TextAlign.Center.also {
                                LineHeightStyle(
                                    alignment = LineHeightStyle.Alignment.Center,
                                    trim = LineHeightStyle.Trim.None
                                )
                            }
                        )
                    }
                }
                Box {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        IconButton(
                            onClick = onShare,
                            modifier = Modifier.size(56.dp).clip(CircleShape)
                        ) {
                            Icon(Icons.Filled.Share, contentDescription = null)
                        }
                        Text(
                            text = stringResource(id = R.string.send_log),
                            modifier = Modifier.padding(top = 16.dp),
                            textAlign = TextAlign.Center.also {
                                LineHeightStyle(
                                    alignment = LineHeightStyle.Alignment.Center,
                                    trim = LineHeightStyle.Trim.None
                                )
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun UninstallItem(
    navigator: DestinationsNavigator,
    withLoading: suspend (suspend () -> Unit) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val uninstallConfirmDialog = rememberConfirmDialog()
    val showTodo = {
        Toast.makeText(context, context.getString(R.string.feature_not_implemented), Toast.LENGTH_SHORT).show()
    }
    val uninstallDialog = rememberUninstallDialog { uninstallType ->
        scope.launch {
            val result = uninstallConfirmDialog.awaitConfirm(
                title = context.getString(uninstallType.title),
                content = context.getString(uninstallType.message)
            )
            if (result == ConfirmResult.Confirmed) {
                withLoading {
                    when (uninstallType) {
                        UninstallType.TEMPORARY -> showTodo()
                        UninstallType.PERMANENT -> navigator.navigate(
                            FlashScreenDestination(FlashIt.FlashUninstall)
                        )

                        UninstallType.RESTORE_STOCK_IMAGE -> navigator.navigate(
                            FlashScreenDestination(FlashIt.FlashRestore)
                        )

                        UninstallType.NONE -> Unit
                    }
                }
            }
        }
    }
    val uninstall = stringResource(id = R.string.settings_uninstall)
    ArrowPreference(
        title = uninstall,
        modifier = modifier,
        startAction = { Icon(Icons.Filled.Delete, uninstall) },
        onClick = { uninstallDialog.show() }
    )
}

enum class UninstallType(val title: Int, val message: Int, val icon: ImageVector) {
    TEMPORARY(
        R.string.settings_uninstall_temporary,
        R.string.settings_uninstall_temporary_message,
        Icons.Filled.Delete
    ),
    PERMANENT(
        R.string.settings_uninstall_permanent,
        R.string.settings_uninstall_permanent_message,
        Icons.Filled.DeleteForever
    ),
    RESTORE_STOCK_IMAGE(
        R.string.settings_restore_stock_image,
        R.string.settings_restore_stock_image_message,
        Icons.AutoMirrored.Filled.Undo
    ),
    NONE(0, 0, Icons.Filled.Delete)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun rememberUninstallDialog(onSelected: (UninstallType) -> Unit): DialogHandle {
    return rememberCustomDialog { dismiss ->
        val options = listOf(
            // UninstallType.TEMPORARY,
            UninstallType.PERMANENT,
            UninstallType.RESTORE_STOCK_IMAGE
        )
        val listOptions = options.map {
            ListOption(
                titleText = stringResource(it.title),
                subtitleText = if (it.message != 0) stringResource(it.message) else null,
                icon = IconSource(it.icon)
            )
        }

        var selection = UninstallType.NONE
        ListDialog(
            state = rememberUseCaseState(visible = true, onFinishedRequest = {
                if (selection != UninstallType.NONE) {
                    onSelected(selection)
                }
            }, onCloseRequest = {
                dismiss()
            }),
            header = Header.Default(title = stringResource(R.string.settings_uninstall)),
            selection = ListSelection.Single(
                showRadioButtons = false,
                options = listOptions,
            ) { index, _ ->
                selection = options[index]
            }
        )
    }
}

@Composable
private fun TopBar(
    scrollBehavior: ScrollBehavior? = null,
    navigator: DestinationsNavigator? = null,
) {
    TopAppBar(
        title = stringResource(R.string.settings),
        largeTitle = stringResource(R.string.settings),
        actions = {
            com.rifsxd.ksunext.ui.customize.AmbaGlassIconDropdownMenu(
                entry = DropdownEntry(
                    items = listOf(
                        DropdownItem(
                            text = stringResource(R.string.ambasu_conflict_check),
                            selected = false,
                            onClick = {
                                navigator?.navigate(ModuleConflictsScreenDestination)
                            }
                        ),
                    )
                ),
            ) {
                Icon(
                    imageVector = Icons.Filled.MoreVert,
                    contentDescription = stringResource(R.string.ambasu_conflict_check)
                )
            }
        },
        scrollBehavior = scrollBehavior
    )
}

@Preview
@Composable
private fun SettingsPreview() {
    SettingScreen(EmptyDestinationsNavigator)
}


// ---------------------------------------------------------------------------
// AmbaSU10: PIN set/change/remove flow
// ---------------------------------------------------------------------------

private enum class PinFlow { SET_NEW, SET_CONFIRM, CHANGE_VERIFY, CHANGE_NEW, CHANGE_CONFIRM, REMOVE }

@Composable
private fun PinFlowSheet(
    flow: PinFlow,
    onDismiss: () -> Unit,
    onDone: (Int) -> Unit,
) {
    val context = LocalContext.current
    var step by remember { mutableStateOf(flow) }
    var firstPin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val lockoutSec = remember {
        com.rifsxd.ksunext.ui.customize.PinLockManager.lockoutSecondsLeft(context)
    }

    val title = when (step) {
        PinFlow.SET_NEW, PinFlow.CHANGE_NEW -> stringResource(R.string.ambasu_pin_enter_new)
        PinFlow.SET_CONFIRM, PinFlow.CHANGE_CONFIRM -> stringResource(R.string.ambasu_pin_confirm)
        PinFlow.CHANGE_VERIFY, PinFlow.REMOVE -> stringResource(R.string.ambasu_pin_enter_current)
    }

    com.rifsxd.ksunext.ui.customize.AmbaGlassSheet(
        show = true,
        title = stringResource(R.string.ambasu_pin_title),
        onDismissRequest = onDismiss
    ) {
        com.rifsxd.ksunext.ui.customize.PinPad(
            title = title,
            error = error,
            lockedSeconds = if (step == PinFlow.CHANGE_VERIFY || step == PinFlow.REMOVE) lockoutSec else 0,
            onSubmit = { pin ->
                when (step) {
                    PinFlow.SET_NEW -> {
                        firstPin = pin
                        error = null
                        step = PinFlow.SET_CONFIRM
                    }
                    PinFlow.SET_CONFIRM -> {
                        if (pin == firstPin) {
                            com.rifsxd.ksunext.ui.customize.PinLockManager.setPin(context, pin)
                            onDone(R.string.ambasu_pin_set_done)
                        } else {
                            error = context.getString(R.string.ambasu_pin_mismatch)
                            step = PinFlow.SET_NEW
                        }
                    }
                    PinFlow.CHANGE_VERIFY -> {
                        if (com.rifsxd.ksunext.ui.customize.PinLockManager.verify(context, pin)) {
                            error = null
                            step = PinFlow.CHANGE_NEW
                        } else {
                            error = context.getString(R.string.ambasu_pin_wrong)
                        }
                    }
                    PinFlow.CHANGE_NEW -> {
                        firstPin = pin
                        error = null
                        step = PinFlow.CHANGE_CONFIRM
                    }
                    PinFlow.CHANGE_CONFIRM -> {
                        if (pin == firstPin) {
                            com.rifsxd.ksunext.ui.customize.PinLockManager.setPin(context, pin)
                            onDone(R.string.ambasu_pin_set_done)
                        } else {
                            error = context.getString(R.string.ambasu_pin_mismatch)
                            step = PinFlow.CHANGE_NEW
                        }
                    }
                    PinFlow.REMOVE -> {
                        if (com.rifsxd.ksunext.ui.customize.PinLockManager.verify(context, pin)) {
                            com.rifsxd.ksunext.ui.customize.PinLockManager.removePin(context)
                            onDone(R.string.ambasu_pin_removed)
                        } else {
                            error = context.getString(R.string.ambasu_pin_wrong)
                        }
                    }
                }
            }
        )
    }
}
