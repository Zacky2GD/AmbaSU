package com.rifsxd.ksunext.ui.util

import com.rifsxd.ksunext.Natives
import com.rifsxd.ksunext.ksuApp
import com.rifsxd.ksunext.ui.customize.DiagLog
import com.topjohnwu.superuser.Shell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * AmbaSU23: self-repair for the "Not installed" cycle.
 *
 * Root cause (kernel evidence): the kernel crowns the manager by
 * APK signature against the upstream KernelSU-Next cert compiled
 * into the LKM (throne_tracker.c / apk_sign.c). AmbaSU's cert can
 * never pass that search, so its crown only survives while the
 * kernel takes the "manager uid unchanged" path. Any throne
 * invalidation during a package update strands AmbaSU uncrowned:
 * no driver fd, no root shell, and the old hash-gated daemon
 * refresh did nothing because the ksud file was healthy.
 *
 * Repair layers:
 * 1. ksud crowns the AmbaSU-signed manager itself at boot
 *    (manager_crown.rs, CHANGE_MANAGER_UID as root).
 * 2. This planner diagnoses the live state and, when a root shell
 *    is reachable, repairs in-session: reinstall + verify the
 *    daemon, then ask ksud to crown (`crown-manager`).
 * 3. When no root shell is reachable but the kernel is present,
 *    the fix is one reboot: ksud crowns at post-fs-data.
 */
object DaemonRepair {

    const val FLAG_MANAGER = DaemonRepairPlanner.FLAG_MANAGER
    const val EXPECTED_CONTEXT = "u:object_r:ksu_file:s0"

    fun plan(state: DaemonState): List<RepairAction> =
        DaemonRepairPlanner.plan(state)

    data class RepairOutcome(
        val state: DaemonState,
        val actions: List<RepairAction>,
        val repaired: Boolean,
        val needsReboot: Boolean,
        val log: List<String>,
    )

    private fun bundledDaemonPath(): String =
        ksuApp.applicationInfo.nativeLibraryDir + File.separator + "libksud.so"

    private fun libadbrootPath(): String =
        File(ksuApp.applicationInfo.nativeLibraryDir, "libadbroot.so").absolutePath

    private fun shellLines(shell: Shell, command: String): List<String> {
        val out = ArrayList<String>()
        shell.newJob().add(command).to(out, null).exec()
        return out
    }

    private fun probeWithShell(shell: Shell, rootOk: Boolean, log: MutableList<String>): DaemonState {
        val probe = runCatching { Natives.probeKernelInfo() }.getOrNull()
        val version = probe?.getOrNull(0) ?: 0
        val flags = probe?.getOrNull(1) ?: 0
        val kernelPresent = version > 0
        val isManager = kernelPresent && (flags and FLAG_MANAGER) != 0
        log += "probe: version=$version flags=$flags kernelPresent=$kernelPresent isManager=$isManager"

        var hashMatches: Boolean? = null
        var execOk: Boolean? = null
        var contextOk: Boolean? = null
        var permsOk: Boolean? = null
        if (rootOk) {
            val bundledHash = sha256Hex(File(bundledDaemonPath()))
            val installedHash = shellLines(
                shell, "sha256sum /data/adb/ksud 2>/dev/null | cut -d' ' -f1"
            ).firstOrNull()?.trim()?.lowercase()?.takeIf { it.length == 64 }
            hashMatches = bundledHash != null && installedHash == bundledHash
            log += "daemon hash: installed=${installedHash ?: "missing"} match=$hashMatches"

            val versionOut = shellLines(shell, "/data/adb/ksud --version 2>&1 | head -1")
            execOk = versionOut.firstOrNull()?.contains("ksud") == true
            log += "daemon exec: ok=$execOk out=${versionOut.firstOrNull() ?: ""}"

            val lsOut = shellLines(shell, "ls -lZ /data/adb/ksud 2>/dev/null").firstOrNull() ?: ""
            contextOk = lsOut.contains(EXPECTED_CONTEXT)
            permsOk = lsOut.startsWith("-rwx")
            log += "daemon file: contextOk=$contextOk permsOk=$permsOk ls=$lsOut"
        }
        return DaemonState(
            kernelPresent = kernelPresent,
            isManager = isManager,
            rootShellOk = rootOk,
            daemonHashMatches = hashMatches,
            daemonExecOk = execOk,
            daemonContextOk = contextOk,
            daemonPermsOk = permsOk,
        )
    }

    suspend fun probeState(): DaemonState = withContext(Dispatchers.IO) {
        DiagLog.init(ksuApp)
        val log = mutableListOf<String>()
        val shell = createRootShell(true)
        val rootOk = shellLines(shell, "id -u").firstOrNull()?.trim() == "0"
        log += "root shell: ok=$rootOk"
        val state = probeWithShell(shell, rootOk, log)
        log.forEach { DiagLog.log("repair", it) }
        state
    }

    private fun verifyDaemon(shell: Shell, log: MutableList<String>): Boolean {
        val state = probeWithShell(shell, rootOk = true, log)
        val ok = state.daemonHashMatches == true &&
            state.daemonExecOk == true &&
            state.daemonContextOk == true &&
            state.daemonPermsOk == true
        log += "verify daemon: ok=$ok"
        return ok
    }

    /**
     * Run the repair plan. Returns what was found and done; the UI
     * renders it and offers a reboot when [RepairOutcome.needsReboot].
     */
    suspend fun runRepair(): RepairOutcome = withContext(Dispatchers.IO) {
        DiagLog.init(ksuApp)
        val log = mutableListOf<String>()
        val shell = createRootShell(true)
        val rootOk = shellLines(shell, "id -u").firstOrNull()?.trim() == "0"
        log += "root shell: ok=$rootOk"
        var state = probeWithShell(shell, rootOk, log)
        val actions = plan(state)
        log += "plan: $actions"

        var repaired = false
        var needsReboot = false

        for (action in actions) {
            when (action) {
                RepairAction.NONE -> repaired = true
                RepairAction.OPEN_INSTALL_SCREEN -> Unit
                RepairAction.INSTALL_DAEMON -> {
                    val ok = execKsud("install --libadbroot ${libadbrootPath()}", true)
                    log += "ksud install: result=$ok"
                    repaired = ok && verifyDaemon(shell, log)
                    if (!repaired) {
                        log += "retrying ksud install once"
                        val ok2 = execKsud("install --libadbroot ${libadbrootPath()}", true)
                        log += "ksud install retry: result=$ok2"
                        repaired = ok2 && verifyDaemon(shell, log)
                    }
                    needsReboot = true
                }
                RepairAction.FIX_DAEMON_FILE -> {
                    shellLines(shell, "chmod 755 /data/adb/ksud")
                    shellLines(shell, "chcon $EXPECTED_CONTEXT /data/adb/ksud 2>/dev/null || restorecon /data/adb/ksud")
                    repaired = verifyDaemon(shell, log)
                    if (!repaired) {
                        val ok = execKsud("install --libadbroot ${libadbrootPath()}", true)
                        log += "ksud install after file fix failed: result=$ok"
                        repaired = ok && verifyDaemon(shell, log)
                        needsReboot = true
                    }
                }
                RepairAction.CROWN_VIA_ROOT_SHELL -> {
                    val out = shellLines(shell, "${bundledDaemonPath()} crown-manager 2>&1")
                    log += "crown-manager: ${out.joinToString(" | ")}"
                    state = probeWithShell(shell, rootOk = true, log)
                    repaired = state.isManager
                    needsReboot = !repaired
                }
                RepairAction.REBOOT_TO_CROWN -> {
                    needsReboot = true
                }
            }
        }

        state = probeWithShell(shell, rootOk, log)
        if (state.isManager) {
            repaired = true
            needsReboot = false
        }
        log.forEach { DiagLog.log("repair", it) }
        RepairOutcome(state, actions, repaired, needsReboot, log)
    }

    suspend fun rebootNow(): Boolean = withContext(Dispatchers.IO) {
        val shell = createRootShell(true)
        val rootOk = shellLines(shell, "id -u").firstOrNull()?.trim() == "0"
        if (!rootOk) return@withContext false
        shellLines(shell, "svc power reboot || reboot")
        true
    }
}
