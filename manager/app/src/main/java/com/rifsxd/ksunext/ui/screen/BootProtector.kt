package com.rifsxd.ksunext.ui.screen

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Timer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.dropUnlessResumed
import com.ramcosta.composedestinations.annotation.Destination
import com.ramcosta.composedestinations.annotation.RootGraph
import com.ramcosta.composedestinations.navigation.DestinationsNavigator
import com.rifsxd.ksunext.R
import com.rifsxd.ksunext.ui.LocalNavBarEnabled
import com.rifsxd.ksunext.ui.LocalScrollState
import com.rifsxd.ksunext.ui.component.ConfirmResult
import com.rifsxd.ksunext.ui.component.HyperOsCard
import com.rifsxd.ksunext.ui.component.SwitchItem
import com.rifsxd.ksunext.ui.component.TonalIconChip
import com.rifsxd.ksunext.ui.component.rememberConfirmDialog
import com.rifsxd.ksunext.ui.component.rememberLoadingDialog
import com.rifsxd.ksunext.ui.util.BootProtectorStatus
import com.rifsxd.ksunext.ui.util.LocalSnackbarHost
import com.rifsxd.ksunext.ui.util.ProtectorModule
import com.rifsxd.ksunext.ui.util.buildDiagnosticsZip
import com.rifsxd.ksunext.ui.util.clearBootProtectorLog
import com.rifsxd.ksunext.ui.util.getBootProtectorStatus
import com.rifsxd.ksunext.ui.util.guideStop
import com.rifsxd.ksunext.ui.util.listProtectorModules
import com.rifsxd.ksunext.ui.util.restoreModuleSnapshot
import com.rifsxd.ksunext.ui.util.snapshotModulesNow
import com.rifsxd.ksunext.ui.util.prepareSafeReboot
import com.rifsxd.ksunext.ui.util.reboot
import com.rifsxd.ksunext.ui.util.setBootProtectorConfig
import com.rifsxd.ksunext.ui.util.setModuleTrial
import com.rifsxd.ksunext.ui.util.simulateBootProtector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SnackbarHost
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.WindowDropdownPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.text.DateFormat
import java.util.Date

/**
 * AmbaSU29: built-in bootloop protector settings. ksud writes a boot
 * marker at post-fs-data and clears it at boot-completed; repeated failed
 * boots trigger the configured rescue before module scripts run.
 */
@Destination<RootGraph>
@Composable
fun BootProtectorScreen(navigator: DestinationsNavigator) {
    val scrollBehavior = MiuixScrollBehavior()
    val snackBarHost = LocalSnackbarHost.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scheme = MiuixTheme.colorScheme
    val loadingDialog = rememberLoadingDialog()
    val confirmDialog = rememberConfirmDialog()

    val scrollState = LocalScrollState.current
    val navBarEnabled = LocalNavBarEnabled.current
    val isNavBarHidden = (scrollState?.isScrollingDown?.value ?: false) ||
        (navBarEnabled?.value == false)
    val navBarPadding = WindowInsets.navigationBars.asPaddingValues()
        .calculateBottomPadding() + if (isNavBarHidden) 0.dp else 112.dp

    var status by remember { mutableStateOf(BootProtectorStatus()) }
    var modules by remember { mutableStateOf<List<ProtectorModule>>(emptyList()) }
    var updating by remember { mutableStateOf(false) }

    fun refresh() {
        scope.launch {
            status = getBootProtectorStatus()
            modules = listProtectorModules()
        }
    }

    LaunchedEffect(Unit) { refresh() }

    fun applyConfig(pairs: Map<String, String>) {
        if (updating) return
        updating = true
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching { setBootProtectorConfig(pairs) }.getOrDefault(false)
            }
            updating = false
            if (ok) {
                status = getBootProtectorStatus()
            } else {
                Toast.makeText(
                    context,
                    context.getString(R.string.ambasu_protector_failed),
                    Toast.LENGTH_LONG,
                ).show()
                refresh()
            }
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            loadingDialog.show()
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val zip = buildDiagnosticsZip(context) ?: return@runCatching false
                    context.contentResolver.openOutputStream(uri)?.use { output ->
                        zip.inputStream().use { it.copyTo(output) }
                    } ?: return@runCatching false
                    true
                }.getOrDefault(false)
            }
            loadingDialog.hide()
            snackBarHost.showSnackbar(
                context.getString(
                    if (ok) R.string.ambasu_protector_export_done
                    else R.string.ambasu_protector_failed
                )
            )
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = stringResource(R.string.ambasu_protector_title),
                largeTitle = stringResource(R.string.ambasu_protector_title),
                navigationIcon = {
                    IconButton(onClick = dropUnlessResumed { navigator.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                    }
                },
                actions = {
                    IconButton(onClick = { refresh() }) {
                        Icon(
                            Icons.Filled.Refresh,
                            contentDescription = stringResource(R.string.ambasu_protector_refresh),
                        )
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
        snackbarHost = {
            SnackbarHost(state = snackBarHost, modifier = Modifier.padding(bottom = navBarPadding))
        },
        contentWindowInsets = WindowInsets.safeDrawing.only(
            WindowInsetsSides.Top + WindowInsetsSides.Horizontal
        ),
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .padding(paddingValues)
                .verticalScroll(rememberScrollState())
                .padding(top = 16.dp)
                .padding(bottom = navBarPadding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Boot health summary
            HyperOsCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TonalIconChip(Icons.Filled.HealthAndSafety, null)
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(
                                text = stringResource(
                                    if (!status.loaded) R.string.ambasu_protector_unavailable
                                    else if (status.enabled) R.string.ambasu_protector_on
                                    else R.string.ambasu_protector_off
                                ),
                                fontSize = 16.sp,
                                color = scheme.onSurface,
                            )
                            Text(
                                text = stringResource(R.string.ambasu_protector_summary),
                                fontSize = 13.sp,
                                color = scheme.onSurface.copy(alpha = 0.6f),
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = stringResource(
                            R.string.ambasu_protector_health,
                            status.failed,
                            status.threshold,
                            formatEpoch(status.lastGood, context),
                        ),
                        fontSize = 13.sp,
                        color = scheme.onSurface.copy(alpha = 0.75f),
                    )
                    if (status.rescuePending || status.incidentEpoch > 0) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = stringResource(
                                R.string.ambasu_protector_last_incident,
                                formatEpoch(status.incidentEpoch, context),
                                status.incidentDisabled.joinToString(", ")
                                    .ifBlank { context.getString(R.string.ambasu_protector_none) },
                                status.incidentMountFrom,
                                status.incidentMountTo,
                            ),
                            fontSize = 13.sp,
                            color = scheme.onSurface.copy(alpha = 0.75f),
                        )
                        if (status.incidentFellBack) {
                            Text(
                                text = stringResource(R.string.ambasu_protector_fell_back),
                                fontSize = 13.sp,
                                color = scheme.onSurface.copy(alpha = 0.75f),
                            )
                        }
                    }
                }
            }

            // Main settings
            HyperOsCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(vertical = 4.dp)) {
                    SwitchItem(
                        icon = Icons.Filled.Shield,
                        title = stringResource(R.string.ambasu_protector_enable),
                        summary = stringResource(R.string.ambasu_protector_enable_summary),
                        checked = status.enabled,
                        enabled = status.loaded && !updating,
                        modifier = Modifier.fillMaxWidth(),
                    ) { checked ->
                        applyConfig(mapOf("enabled" to if (checked) "1" else "0"))
                    }

                    val thresholdOptions = listOf(1, 2, 3)
                    WindowDropdownPreference(
                        items = thresholdOptions.map {
                            context.getString(R.string.ambasu_protector_threshold_value, it)
                        },
                        selectedIndex = thresholdOptions.indexOf(status.threshold)
                            .takeIf { it >= 0 } ?: 1,
                        title = stringResource(R.string.ambasu_protector_threshold),
                        summary = stringResource(R.string.ambasu_protector_threshold_summary),
                        startAction = { TonalIconChip(Icons.Filled.RestartAlt, null) },
                        enabled = status.loaded && !updating,
                        onSelectedIndexChange = { index ->
                            applyConfig(mapOf("threshold" to thresholdOptions[index].toString()))
                        },
                    )

                    val actionOptions = listOf("all", "new", "mount")
                    val actionLabels = listOf(
                        stringResource(R.string.ambasu_protector_action_all),
                        stringResource(R.string.ambasu_protector_action_new),
                        stringResource(R.string.ambasu_protector_action_mount),
                    )
                    WindowDropdownPreference(
                        items = actionLabels,
                        selectedIndex = actionOptions.indexOf(status.action)
                            .takeIf { it >= 0 } ?: 0,
                        title = stringResource(R.string.ambasu_protector_action),
                        summary = stringResource(R.string.ambasu_protector_action_summary),
                        startAction = { TonalIconChip(Icons.Filled.HealthAndSafety, null) },
                        enabled = status.loaded && !updating,
                        onSelectedIndexChange = { index ->
                            applyConfig(mapOf("action" to actionOptions[index]))
                        },
                    )

                    val timeoutOptions = listOf(60L, 120L, 180L, 300L)
                    WindowDropdownPreference(
                        items = timeoutOptions.map {
                            context.getString(R.string.ambasu_protector_timeout_value, it)
                        },
                        selectedIndex = timeoutOptions.indexOf(status.timeoutSecs)
                            .takeIf { it >= 0 } ?: 2,
                        title = stringResource(R.string.ambasu_protector_timeout),
                        summary = stringResource(R.string.ambasu_protector_timeout_summary),
                        startAction = { TonalIconChip(Icons.Filled.Timer, null) },
                        enabled = status.loaded && !updating,
                        onSelectedIndexChange = { index ->
                            applyConfig(mapOf("timeout" to timeoutOptions[index].toString()))
                        },
                    )

                    SwitchItem(
                        icon = Icons.Filled.Shield,
                        title = stringResource(R.string.ambasu_protector_keep_lsposed),
                        summary = stringResource(R.string.ambasu_protector_keep_lsposed_summary),
                        checked = status.protectLsposed,
                        enabled = status.loaded && !updating,
                        modifier = Modifier.fillMaxWidth(),
                    ) { checked ->
                        applyConfig(mapOf("protect_lsposed" to if (checked) "1" else "0"))
                    }

                    SwitchItem(
                        icon = Icons.Filled.Shield,
                        title = stringResource(R.string.ambasu_protector_keep_zygisk),
                        summary = stringResource(R.string.ambasu_protector_keep_zygisk_summary),
                        checked = status.protectZygisk,
                        enabled = status.loaded && !updating,
                        modifier = Modifier.fillMaxWidth(),
                    ) { checked ->
                        applyConfig(mapOf("protect_zygisk" to if (checked) "1" else "0"))
                    }
                }
            }

            // Actions: simulate, safe reboot, export, clear
            HyperOsCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(vertical = 4.dp)) {
                    ArrowPreference(
                        title = stringResource(R.string.ambasu_protector_simulate),
                        summary = stringResource(R.string.ambasu_protector_simulate_summary),
                        startAction = { TonalIconChip(Icons.Filled.PlayArrow, null) },
                        enabled = status.loaded && !updating,
                        onClick = {
                            scope.launch {
                                val sim = simulateBootProtector()
                                val body = if (sim == null) {
                                    context.getString(R.string.ambasu_protector_failed)
                                } else {
                                    context.getString(
                                        R.string.ambasu_protector_simulate_result,
                                        if (sim.wouldTriggerNextFailure) {
                                            context.getString(R.string.ambasu_protector_yes)
                                        } else {
                                            context.getString(R.string.ambasu_protector_no)
                                        },
                                        sim.action,
                                        sim.disable.joinToString(", ")
                                            .ifBlank {
                                                context.getString(R.string.ambasu_protector_none)
                                            },
                                        sim.mountFrom,
                                        sim.mountTo,
                                    ) + if (sim.fellBack) {
                                        "\n" + context.getString(
                                            R.string.ambasu_protector_fell_back
                                        )
                                    } else {
                                        ""
                                    }
                                }
                                confirmDialog.showConfirm(
                                    title = context.getString(
                                        R.string.ambasu_protector_simulate
                                    ),
                                    content = body,
                                )
                            }
                        },
                    )
                    ArrowPreference(
                        title = stringResource(R.string.ambasu_protector_safe_reboot),
                        summary = stringResource(R.string.ambasu_protector_safe_reboot_summary),
                        startAction = { TonalIconChip(Icons.Filled.RestartAlt, null) },
                        enabled = status.loaded && !updating,
                        onClick = {
                            scope.launch {
                                val result = confirmDialog.awaitConfirm(
                                    title = context.getString(
                                        R.string.ambasu_protector_safe_reboot
                                    ),
                                    content = context.getString(
                                        R.string.ambasu_protector_safe_reboot_confirm
                                    ),
                                )
                                if (result is ConfirmResult.Confirmed) {
                                    val disabled = withContext(Dispatchers.IO) {
                                        runCatching { prepareSafeReboot() }.getOrNull()
                                    }
                                    if (disabled == null) {
                                        Toast.makeText(
                                            context,
                                            context.getString(
                                                R.string.ambasu_protector_failed
                                            ),
                                            Toast.LENGTH_LONG,
                                        ).show()
                                    } else {
                                        reboot()
                                    }
                                }
                            }
                        },
                    )
                    ArrowPreference(
                        title = stringResource(R.string.ambasu_protector_export),
                        summary = stringResource(R.string.ambasu_protector_export_summary),
                        startAction = { TonalIconChip(Icons.Filled.BugReport, null) },
                        enabled = status.loaded && !updating,
                        onClick = { exportLauncher.launch("ambasu-diagnostics.zip") },
                    )
                    ArrowPreference(
                        title = stringResource(R.string.ambasu_protector_clear_log),
                        summary = stringResource(R.string.ambasu_protector_clear_log_summary),
                        startAction = { TonalIconChip(Icons.Filled.DeleteSweep, null) },
                        enabled = status.loaded && !updating,
                        onClick = {
                            scope.launch {
                                val ok = withContext(Dispatchers.IO) {
                                    runCatching { clearBootProtectorLog() }
                                        .getOrDefault(false)
                                }
                                if (ok) refresh() else Toast.makeText(
                                    context,
                                    context.getString(R.string.ambasu_protector_failed),
                                    Toast.LENGTH_LONG,
                                ).show()
                            }
                        },
                    )
                }
            }

            // Whitelist: modules never disabled by a rescue
            if (modules.isNotEmpty()) {
                HyperOsCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(vertical = 4.dp)) {
                        Text(
                            text = stringResource(R.string.ambasu_protector_whitelist),
                            fontSize = 15.sp,
                            color = scheme.onSurface,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        )
                        Text(
                            text = stringResource(R.string.ambasu_protector_whitelist_summary),
                            fontSize = 13.sp,
                            color = scheme.onSurface.copy(alpha = 0.6f),
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                        modules.forEach { module ->
                            SwitchItem(
                                icon = null,
                                title = module.name,
                                summary = module.id,
                                checked = module.id in status.whitelist,
                                enabled = status.loaded && !updating,
                                modifier = Modifier.fillMaxWidth(),
                            ) { checked ->
                                val next = if (checked) {
                                    (status.whitelist + module.id).distinct()
                                } else {
                                    status.whitelist - module.id
                                }
                                applyConfig(mapOf("whitelist" to next.joinToString(",")))
                            }
                        }
                    }
                }

                // One-boot trial modules
                HyperOsCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(vertical = 4.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        ) {
                            TonalIconChip(Icons.Filled.Science, null)
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text(
                                    text = stringResource(R.string.ambasu_protector_trial),
                                    fontSize = 15.sp,
                                    color = scheme.onSurface,
                                )
                                Text(
                                    text = stringResource(
                                        R.string.ambasu_protector_trial_summary
                                    ),
                                    fontSize = 13.sp,
                                    color = scheme.onSurface.copy(alpha = 0.6f),
                                )
                            }
                        }
                        modules.forEach { module ->
                            val trialState = status.trials[module.id]
                            SwitchItem(
                                icon = null,
                                title = module.name,
                                summary = when (trialState) {
                                    "armed" -> context.getString(
                                        R.string.ambasu_protector_trial_armed
                                    )
                                    "active" -> context.getString(
                                        R.string.ambasu_protector_trial_active
                                    )
                                    else -> module.id
                                },
                                checked = trialState != null,
                                enabled = status.loaded && !updating,
                                modifier = Modifier.fillMaxWidth(),
                            ) { checked ->
                                if (updating) return@SwitchItem
                                updating = true
                                scope.launch {
                                    val ok = withContext(Dispatchers.IO) {
                                        runCatching { setModuleTrial(module.id, checked) }
                                            .getOrDefault(false)
                                    }
                                    updating = false
                                    if (ok) {
                                        if (checked) Toast.makeText(
                                            context,
                                            context.getString(
                                                R.string.ambasu_protector_trial_armed_toast
                                            ),
                                            Toast.LENGTH_LONG,
                                        ).show()
                                        refresh()
                                    } else {
                                        Toast.makeText(
                                            context,
                                            context.getString(
                                                R.string.ambasu_protector_failed
                                            ),
                                            Toast.LENGTH_LONG,
                                        ).show()
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // AmbaSU41: conclusion preview is developer-menu only;
            // guided re-enable progress stays here while a plan is active.
            if (status.guidedActive) {
            HyperOsCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(vertical = 4.dp)) {
                    if (status.guidedActive) {
                        ArrowPreference(
                            title = stringResource(
                                R.string.ambasu_protector_guided_active
                            ),
                            summary = stringResource(
                                R.string.ambasu_protector_guided_active_summary,
                                status.guidedQueue.size,
                                status.guidedCurrent.ifBlank {
                                    context.getString(R.string.ambasu_protector_none)
                                },
                            ),
                            startAction = {
                                TonalIconChip(Icons.Filled.HealthAndSafety, null)
                            },
                            onClick = { ConclusionState.open() },
                        )
                        ArrowPreference(
                            title = stringResource(
                                R.string.ambasu_protector_guided_stop
                            ),
                            summary = stringResource(
                                R.string.ambasu_conclusion_opt_keep_risk
                            ),
                            startAction = {
                                TonalIconChip(Icons.Filled.DeleteSweep, null)
                            },
                            enabled = status.loaded && !updating,
                            onClick = {
                                scope.launch {
                                    val ok = withContext(Dispatchers.IO) {
                                        runCatching { guideStop() }
                                            .getOrDefault(false)
                                    }
                                    if (ok) refresh() else Toast.makeText(
                                        context,
                                        context.getString(
                                            R.string.ambasu_protector_failed
                                        ),
                                        Toast.LENGTH_LONG,
                                    ).show()
                                }
                            },
                        )
                    }
                }
            }
            }

            // AmbaSU30: last-known-good snapshot
            HyperOsCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(vertical = 4.dp)) {
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                        Text(
                            text = stringResource(R.string.ambasu_protector_snapshot),
                            fontSize = 15.sp,
                            color = scheme.onSurface,
                        )
                        Text(
                            text = stringResource(
                                R.string.ambasu_protector_snapshot_summary
                            ),
                            fontSize = 13.sp,
                            color = scheme.onSurface.copy(alpha = 0.6f),
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = if (status.snapshotEpoch > 0) {
                                context.getString(
                                    R.string.ambasu_protector_snapshot_info,
                                    formatEpoch(status.snapshotEpoch, context),
                                    status.snapshotModules,
                                    status.snapshotMount,
                                )
                            } else {
                                context.getString(
                                    R.string.ambasu_protector_snapshot_none
                                )
                            },
                            fontSize = 13.sp,
                            color = scheme.onSurface.copy(alpha = 0.75f),
                        )
                    }
                    ArrowPreference(
                        title = stringResource(R.string.ambasu_protector_snapshot_now),
                        summary = stringResource(
                            R.string.ambasu_protector_snapshot_summary
                        ),
                        startAction = { TonalIconChip(Icons.Filled.History, null) },
                        enabled = status.loaded && !updating,
                        onClick = {
                            scope.launch {
                                val ok = withContext(Dispatchers.IO) {
                                    runCatching { snapshotModulesNow() }
                                        .getOrDefault(false)
                                }
                                if (ok) refresh() else Toast.makeText(
                                    context,
                                    context.getString(
                                        R.string.ambasu_protector_failed
                                    ),
                                    Toast.LENGTH_LONG,
                                ).show()
                            }
                        },
                    )
                    ArrowPreference(
                        title = stringResource(
                            R.string.ambasu_protector_snapshot_restore
                        ),
                        summary = stringResource(
                            R.string.ambasu_protector_snapshot_restore_confirm
                        ),
                        startAction = { TonalIconChip(Icons.Filled.RestartAlt, null) },
                        enabled = status.loaded && !updating &&
                            status.snapshotEpoch > 0,
                        onClick = {
                            scope.launch {
                                val result = confirmDialog.awaitConfirm(
                                    title = context.getString(
                                        R.string.ambasu_protector_snapshot_restore
                                    ),
                                    content = context.getString(
                                        R.string
                                            .ambasu_protector_snapshot_restore_confirm
                                    ),
                                )
                                if (result is ConfirmResult.Confirmed) {
                                    val restored = withContext(Dispatchers.IO) {
                                        runCatching { restoreModuleSnapshot() }
                                            .getOrNull()
                                    }
                                    if (restored == null) {
                                        Toast.makeText(
                                            context,
                                            context.getString(
                                                R.string.ambasu_protector_failed
                                            ),
                                            Toast.LENGTH_LONG,
                                        ).show()
                                    } else {
                                        snackBarHost.showSnackbar(
                                            context.getString(
                                                R.string
                                                    .ambasu_protector_snapshot_done,
                                                restored.first.size,
                                                restored.second.size,
                                            )
                                        )
                                        refresh()
                                    }
                                }
                            }
                        },
                    )
                }
            }

            // AmbaSU30: incident history + culprit statistics
            HyperOsCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TonalIconChip(Icons.Filled.History, null)
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = stringResource(
                                R.string.ambasu_protector_incidents
                            ),
                            fontSize = 15.sp,
                            color = scheme.onSurface,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    if (status.incidentHistory.isEmpty()) {
                        Text(
                            text = stringResource(
                                R.string.ambasu_protector_incidents_empty
                            ),
                            fontSize = 13.sp,
                            color = scheme.onSurface.copy(alpha = 0.7f),
                        )
                    }
                    status.incidentHistory.takeLast(10).reversed()
                        .forEach { incident ->
                            Text(
                                text = context.getString(
                                    R.string.ambasu_protector_incident_row,
                                    formatEpoch(incident.epoch, context),
                                    incident.action,
                                    incident.disabled.size,
                                    incident.suspect.ifBlank {
                                        context.getString(
                                            R.string.ambasu_protector_none
                                        )
                                    },
                                ),
                                fontSize = 13.sp,
                                color = scheme.onSurface.copy(alpha = 0.75f),
                                modifier = Modifier.padding(vertical = 2.dp),
                            )
                        }
                    if (status.culpritStats.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = stringResource(
                                R.string.ambasu_protector_culprits
                            ),
                            fontSize = 15.sp,
                            color = scheme.onSurface,
                        )
                        Spacer(Modifier.height(6.dp))
                        status.culpritStats.forEach { (id, count) ->
                            Text(
                                text = context.getString(
                                    R.string.ambasu_protector_culprit_row,
                                    id,
                                    count,
                                ),
                                fontSize = 13.sp,
                                color = scheme.onSurface.copy(alpha = 0.75f),
                                modifier = Modifier.padding(vertical = 2.dp),
                            )
                        }
                    }
                }
            }

            // AmbaSU30: boot time graph
            HyperOsCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TonalIconChip(Icons.Filled.Timer, null)
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(
                                text = stringResource(
                                    R.string.ambasu_protector_boottimes
                                ),
                                fontSize = 15.sp,
                                color = scheme.onSurface,
                            )
                            Text(
                                text = stringResource(
                                    R.string.ambasu_protector_boottimes_summary
                                ),
                                fontSize = 13.sp,
                                color = scheme.onSurface.copy(alpha = 0.6f),
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    if (status.bootTimes.isEmpty()) {
                        Text(
                            text = stringResource(
                                R.string.ambasu_protector_boottimes_empty
                            ),
                            fontSize = 13.sp,
                            color = scheme.onSurface.copy(alpha = 0.7f),
                        )
                    } else {
                        val times = status.bootTimes.takeLast(14)
                        val maxDuration = times.maxOf { it.second }.coerceAtLeast(1)
                        val barColor = scheme.primary
                        Canvas(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(96.dp)
                        ) {
                            val slot = size.width / times.size
                            val barWidth = slot * 0.55f
                            times.forEachIndexed { index, (_, duration) ->
                                val barHeight =
                                    size.height * duration.toFloat() / maxDuration
                                drawRoundRect(
                                    color = barColor,
                                    topLeft = androidx.compose.ui.geometry.Offset(
                                        x = index * slot + (slot - barWidth) / 2,
                                        y = size.height - barHeight,
                                    ),
                                    size = androidx.compose.ui.geometry.Size(
                                        barWidth,
                                        barHeight,
                                    ),
                                    cornerRadius = androidx.compose.ui.geometry
                                        .CornerRadius(6f, 6f),
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = times.joinToString("  ") { "${it.second}s" },
                            fontSize = 12.sp,
                            color = scheme.onSurface.copy(alpha = 0.65f),
                        )
                    }
                }
            }

            // Module change history
            if (status.history.isNotEmpty()) {
                HyperOsCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TonalIconChip(Icons.Filled.History, null)
                            Spacer(Modifier.width(12.dp))
                            Text(
                                text = stringResource(R.string.ambasu_protector_history),
                                fontSize = 15.sp,
                                color = scheme.onSurface,
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        status.history.takeLast(15).reversed().forEach { event ->
                            Text(
                                text = "${formatEpoch(event.epoch, context)}  " +
                                    "${event.id}  ${event.event}",
                                fontSize = 13.sp,
                                color = scheme.onSurface.copy(alpha = 0.75f),
                                modifier = Modifier.padding(vertical = 2.dp),
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
        }
    }
}

private fun formatEpoch(epoch: Long, context: android.content.Context): String {
    if (epoch <= 0) return context.getString(R.string.ambasu_protector_never)
    return DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
        .format(Date(epoch * 1000))
}
