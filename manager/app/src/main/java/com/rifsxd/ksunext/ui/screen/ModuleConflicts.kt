package com.rifsxd.ksunext.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.dropUnlessResumed
import com.ramcosta.composedestinations.annotation.Destination
import com.ramcosta.composedestinations.annotation.RootGraph
import com.ramcosta.composedestinations.navigation.DestinationsNavigator
import com.rifsxd.ksunext.R
import com.rifsxd.ksunext.ui.LocalNavBarEnabled
import com.rifsxd.ksunext.ui.LocalScrollState
import com.rifsxd.ksunext.ui.util.LocalSnackbarHost
import com.rifsxd.ksunext.ui.util.module.ConflictCollector
import com.rifsxd.ksunext.ui.util.module.ConflictReport
import com.rifsxd.ksunext.ui.util.module.ConflictSeverity
import com.rifsxd.ksunext.ui.util.module.ConflictType
import com.rifsxd.ksunext.ui.util.module.ModuleConflict
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SnackbarHost
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * AmbaSU22: module conflict detector results. Reached from the
 * 3-dot menu on the Modules screen and the 3-dot menu on Settings.
 * Read-only: it scans module state and explains what clashes and
 * how to fix it; it never changes modules itself.
 */
@Destination<RootGraph>
@Composable
fun ModuleConflictsScreen(navigator: DestinationsNavigator) {
    val scrollBehavior = MiuixScrollBehavior()
    val snackBarHost = LocalSnackbarHost.current
    val scheme = MiuixTheme.colorScheme
    val scope = rememberCoroutineScope()

    val scrollState = LocalScrollState.current
    val navBarEnabled = LocalNavBarEnabled.current
    val isNavBarHidden = (scrollState?.isScrollingDown?.value ?: false) || (navBarEnabled?.value == false)
    val navBarPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() +
        if (isNavBarHidden) 0.dp else 112.dp

    var scanning by remember { mutableStateOf(true) }
    var report by remember { mutableStateOf<ConflictReport?>(null) }
    var failed by remember { mutableStateOf(false) }

    fun runScan() {
        if (scanning && report != null) return
        scanning = true
        failed = false
        scope.launch {
            val result = ConflictCollector.runDetection()
            report = result
            failed = result == null
            scanning = false
        }
    }

    LaunchedEffect(Unit) { runScan() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = stringResource(R.string.ambasu_conflict_title),
                largeTitle = stringResource(R.string.ambasu_conflict_title),
                navigationIcon = {
                    IconButton(onClick = dropUnlessResumed { navigator.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                    }
                },
                actions = {
                    IconButton(onClick = { runScan() }) {
                        Icon(
                            Icons.Filled.Refresh,
                            contentDescription = stringResource(R.string.ambasu_conflict_rescan),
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
        when {
            scanning && report == null -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(paddingValues),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(16.dp))
                    Text(
                        text = stringResource(R.string.ambasu_conflict_scanning),
                        fontSize = 15.sp,
                        color = scheme.onSurface.copy(alpha = 0.72f),
                    )
                }
            }
            failed || report == null -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(paddingValues)
                        .padding(horizontal = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = stringResource(R.string.ambasu_conflict_no_root),
                        fontSize = 15.sp,
                        color = scheme.onSurface.copy(alpha = 0.72f),
                    )
                }
            }
            else -> {
                val current = report!!
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(paddingValues),
                    contentPadding = PaddingValues(
                        start = 16.dp, end = 16.dp, top = 8.dp, bottom = navBarPadding,
                    ),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item { SummaryCard(current) }
                    if (current.conflicts.isEmpty()) {
                        item { AllClearCard() }
                    } else {
                        items(current.conflicts) { conflict ->
                            ConflictCard(conflict)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SummaryCard(report: ConflictReport) {
    val scheme = MiuixTheme.colorScheme
    val errors = report.conflicts.count { it.severity == ConflictSeverity.ERROR }
    val warnings = report.conflicts.count { it.severity == ConflictSeverity.WARNING }
    val infos = report.conflicts.count { it.severity == ConflictSeverity.INFO }
    val errorText = pluralStringResource(R.plurals.ambasu_conflict_error_count, errors, errors)
    val warningText = pluralStringResource(R.plurals.ambasu_conflict_warning_count, warnings, warnings)
    val noteText = pluralStringResource(R.plurals.ambasu_conflict_note_count, infos, infos)
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = stringResource(R.string.ambasu_conflict_summary, errorText, warningText, noteText),
                fontWeight = FontWeight.Bold,
                fontSize = 17.sp,
                color = scheme.onSurface,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.ambasu_conflict_checked, report.moduleCount),
                fontSize = 14.sp,
                color = scheme.onSurface.copy(alpha = 0.72f),
            )
            Text(
                text = stringResource(R.string.ambasu_conflict_mode, report.mountMode),
                fontSize = 14.sp,
                color = scheme.onSurface.copy(alpha = 0.72f),
            )
        }
    }
}

@Composable
private fun AllClearCard() {
    val scheme = MiuixTheme.colorScheme
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                Icons.Filled.CheckCircle,
                contentDescription = null,
                tint = scheme.primary,
                modifier = Modifier.size(44.dp),
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = stringResource(R.string.ambasu_conflict_clear_title),
                fontWeight = FontWeight.Bold,
                fontSize = 17.sp,
                color = scheme.onSurface,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.ambasu_conflict_clear_desc),
                fontSize = 14.sp,
                color = scheme.onSurface.copy(alpha = 0.72f),
            )
        }
    }
}

@Composable
private fun ConflictCard(conflict: ModuleConflict) {
    val scheme = MiuixTheme.colorScheme
    val severityColor = when (conflict.severity) {
        ConflictSeverity.ERROR -> Color(0xFFD32F2F)
        ConflictSeverity.WARNING -> Color(0xFFF9A825)
        ConflictSeverity.INFO -> scheme.primary
    }
    val severityLabel = when (conflict.severity) {
        ConflictSeverity.ERROR -> stringResource(R.string.ambasu_conflict_sev_error)
        ConflictSeverity.WARNING -> stringResource(R.string.ambasu_conflict_sev_warning)
        ConflictSeverity.INFO -> stringResource(R.string.ambasu_conflict_sev_info)
    }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .background(severityColor, CircleShape),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = severityLabel,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    color = severityColor,
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(conflictTitleRes(conflict.type)),
                fontWeight = FontWeight.Bold,
                fontSize = 17.sp,
                color = scheme.onSurface,
            )
            if (conflict.modules.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(
                        R.string.ambasu_conflict_modules,
                        conflict.modules.joinToString(", "),
                    ),
                    fontSize = 14.sp,
                    color = scheme.onSurface.copy(alpha = 0.72f),
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(conflictDescRes(conflict.type)),
                fontSize = 14.sp,
                color = scheme.onSurface.copy(alpha = 0.85f),
            )
            if (conflict.samplePaths.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(
                        R.string.ambasu_conflict_files,
                        conflict.samplePaths.joinToString("\n"),
                    ),
                    fontSize = 13.sp,
                    color = scheme.onSurface.copy(alpha = 0.72f),
                )
                if (conflict.pathCount > conflict.samplePaths.size) {
                    Text(
                        text = stringResource(
                            R.string.ambasu_conflict_files_more,
                            conflict.pathCount - conflict.samplePaths.size,
                        ),
                        fontSize = 13.sp,
                        color = scheme.onSurface.copy(alpha = 0.72f),
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(
                    R.string.ambasu_conflict_fix,
                    stringResource(conflictFixRes(conflict.type)),
                ),
                fontSize = 14.sp,
                color = scheme.onSurface.copy(alpha = 0.85f),
            )
        }
    }
}

private fun conflictTitleRes(type: ConflictType): Int = when (type) {
    ConflictType.MULTIPLE_METAMODULES -> R.string.ambasu_conflict_t_metamodules
    ConflictType.OVERLAPPING_FILES -> R.string.ambasu_conflict_t_overlap
    ConflictType.SELF_MOUNT_POSTFSDATA -> R.string.ambasu_conflict_t_selfmount_early
    ConflictType.SELF_MOUNT_SERVICE -> R.string.ambasu_conflict_t_selfmount_late
    ConflictType.MULTIPLE_ZYGISK -> R.string.ambasu_conflict_t_zygisk
    ConflictType.OVERLAY_NEVER_MOUNTS -> R.string.ambasu_conflict_t_never_mounts
    ConflictType.OVERLAYFS_NO_PROTECTOR -> R.string.ambasu_conflict_t_no_protector
    ConflictType.REMOVE_PENDING -> R.string.ambasu_conflict_t_remove
    ConflictType.DUPLICATE_ID -> R.string.ambasu_conflict_t_duplicate
    ConflictType.ID_MISMATCH -> R.string.ambasu_conflict_t_id_mismatch
    ConflictType.BLOCKING_POSTFSDATA -> R.string.ambasu_conflict_t_blocking
}

private fun conflictDescRes(type: ConflictType): Int = when (type) {
    ConflictType.MULTIPLE_METAMODULES -> R.string.ambasu_conflict_d_metamodules
    ConflictType.OVERLAPPING_FILES -> R.string.ambasu_conflict_d_overlap
    ConflictType.SELF_MOUNT_POSTFSDATA -> R.string.ambasu_conflict_d_selfmount_early
    ConflictType.SELF_MOUNT_SERVICE -> R.string.ambasu_conflict_d_selfmount_late
    ConflictType.MULTIPLE_ZYGISK -> R.string.ambasu_conflict_d_zygisk
    ConflictType.OVERLAY_NEVER_MOUNTS -> R.string.ambasu_conflict_d_never_mounts
    ConflictType.OVERLAYFS_NO_PROTECTOR -> R.string.ambasu_conflict_d_no_protector
    ConflictType.REMOVE_PENDING -> R.string.ambasu_conflict_d_remove
    ConflictType.DUPLICATE_ID -> R.string.ambasu_conflict_d_duplicate
    ConflictType.ID_MISMATCH -> R.string.ambasu_conflict_d_id_mismatch
    ConflictType.BLOCKING_POSTFSDATA -> R.string.ambasu_conflict_d_blocking
}

private fun conflictFixRes(type: ConflictType): Int = when (type) {
    ConflictType.MULTIPLE_METAMODULES -> R.string.ambasu_conflict_f_metamodules
    ConflictType.OVERLAPPING_FILES -> R.string.ambasu_conflict_f_overlap
    ConflictType.SELF_MOUNT_POSTFSDATA -> R.string.ambasu_conflict_f_selfmount_early
    ConflictType.SELF_MOUNT_SERVICE -> R.string.ambasu_conflict_f_selfmount_late
    ConflictType.MULTIPLE_ZYGISK -> R.string.ambasu_conflict_f_zygisk
    ConflictType.OVERLAY_NEVER_MOUNTS -> R.string.ambasu_conflict_f_never_mounts
    ConflictType.OVERLAYFS_NO_PROTECTOR -> R.string.ambasu_conflict_f_no_protector
    ConflictType.REMOVE_PENDING -> R.string.ambasu_conflict_f_remove
    ConflictType.DUPLICATE_ID -> R.string.ambasu_conflict_f_duplicate
    ConflictType.ID_MISMATCH -> R.string.ambasu_conflict_f_id_mismatch
    ConflictType.BLOCKING_POSTFSDATA -> R.string.ambasu_conflict_f_blocking
}
