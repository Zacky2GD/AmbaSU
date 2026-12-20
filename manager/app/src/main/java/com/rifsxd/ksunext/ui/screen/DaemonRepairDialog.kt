package com.rifsxd.ksunext.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.rifsxd.ksunext.R
import com.rifsxd.ksunext.ui.customize.AmbaGlassDialog
import com.rifsxd.ksunext.ui.util.DaemonRepair
import com.rifsxd.ksunext.ui.util.DaemonState
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * AmbaSU23: in-app repair for the lost-crown "Not installed" state.
 * Probes kernel/crown/daemon, runs the DaemonRepair plan, and
 * offers a reboot when ksud must finish the crown at boot.
 */
@Composable
fun DaemonRepairDialog(
    onDismiss: () -> Unit,
    onOpenInstall: () -> Unit,
    onRepaired: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var probing by remember { mutableStateOf(true) }
    var running by remember { mutableStateOf(false) }
    var state by remember { mutableStateOf<DaemonState?>(null) }
    var outcome by remember { mutableStateOf<DaemonRepair.RepairOutcome?>(null) }
    var rebootFailed by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        state = DaemonRepair.probeState()
        probing = false
    }

    AmbaGlassDialog(
        show = true,
        title = stringResource(R.string.ambasu_repair_title),
        onDismissRequest = onDismiss,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.ambasu_repair_explain),
                style = MiuixTheme.textStyles.body2,
            )

            when {
                probing -> Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CircularProgressIndicator()
                    Text(
                        text = stringResource(R.string.ambasu_repair_probing),
                        style = MiuixTheme.textStyles.body1,
                    )
                }

                running -> Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CircularProgressIndicator()
                    Text(
                        text = stringResource(R.string.ambasu_repair_running),
                        style = MiuixTheme.textStyles.body1,
                    )
                }

                else -> {
                    val current = outcome?.state ?: state
                    if (current != null) {
                        DiagnosisLine(
                            stringResource(
                                if (current.kernelPresent) {
                                    R.string.ambasu_repair_kernel_present
                                } else {
                                    R.string.ambasu_repair_kernel_absent
                                }
                            )
                        )
                        DiagnosisLine(
                            stringResource(
                                if (current.isManager) {
                                    R.string.ambasu_repair_crown_ok
                                } else {
                                    R.string.ambasu_repair_crown_lost
                                }
                            )
                        )
                        DiagnosisLine(
                            stringResource(
                                when {
                                    !current.rootShellOk ->
                                        R.string.ambasu_repair_daemon_unknown
                                    current.daemonHashMatches == true &&
                                        current.daemonExecOk == true &&
                                        current.daemonContextOk == true &&
                                        current.daemonPermsOk == true ->
                                        R.string.ambasu_repair_daemon_ok
                                    else -> R.string.ambasu_repair_daemon_bad
                                }
                            )
                        )
                    }

                    val result = outcome
                    if (result != null) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = stringResource(
                                when {
                                    result.repaired && !result.needsReboot ->
                                        R.string.ambasu_repair_done_ok
                                    result.needsReboot ->
                                        R.string.ambasu_repair_done_reboot
                                    else -> R.string.ambasu_repair_failed
                                }
                            ),
                            style = MiuixTheme.textStyles.body1,
                        )
                        if (rebootFailed) {
                            Text(
                                text = stringResource(R.string.ambasu_repair_reboot_manual),
                                style = MiuixTheme.textStyles.body2,
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    text = stringResource(R.string.ambasu_repair_close),
                    onClick = onDismiss,
                )
                val current = outcome?.state ?: state
                if (!probing && !running && current != null && !current.kernelPresent) {
                    Button(
                        onClick = {
                            onDismiss()
                            onOpenInstall()
                        },
                    ) {
                        Text(stringResource(R.string.ambasu_repair_open_install))
                    }
                } else if (!probing && !running && outcome == null) {
                    Button(
                        onClick = {
                            running = true
                            scope.launch {
                                val result = DaemonRepair.runRepair()
                                outcome = result
                                running = false
                                if (result.repaired && !result.needsReboot) {
                                    onRepaired()
                                }
                            }
                        },
                    ) {
                        Text(stringResource(R.string.ambasu_repair_run))
                    }
                } else if (outcome?.needsReboot == true && !running) {
                    Button(
                        onClick = {
                            scope.launch {
                                val ok = DaemonRepair.rebootNow()
                                if (!ok) rebootFailed = true
                            }
                        },
                    ) {
                        Text(stringResource(R.string.ambasu_repair_reboot_now))
                    }
                }
            }
        }
    }
}

@Composable
private fun DiagnosisLine(text: String) {
    Text(
        text = text,
        style = MiuixTheme.textStyles.body1,
    )
}
