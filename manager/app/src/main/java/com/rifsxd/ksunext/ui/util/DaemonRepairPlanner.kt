package com.rifsxd.ksunext.ui.util

typealias DaemonState = DaemonRepairPlanner.DaemonState
typealias RepairAction = DaemonRepairPlanner.RepairAction

/**
 * AmbaSU23: pure repair-decision logic (no Android dependencies,
 * fixture-tested off-device). See DaemonRepair for the executor.
 */
object DaemonRepairPlanner {

    const val FLAG_MANAGER = 1 shl 1

    data class DaemonState(
        val kernelPresent: Boolean,
        val isManager: Boolean,
        val rootShellOk: Boolean,
        val daemonHashMatches: Boolean?,
        val daemonExecOk: Boolean?,
        val daemonContextOk: Boolean?,
        val daemonPermsOk: Boolean?,
    )

    enum class RepairAction {
        NONE,
        INSTALL_DAEMON,
        FIX_DAEMON_FILE,
        CROWN_VIA_ROOT_SHELL,
        REBOOT_TO_CROWN,
        OPEN_INSTALL_SCREEN,
    }

    fun plan(state: DaemonState): List<RepairAction> {
        if (!state.kernelPresent) {
            return listOf(RepairAction.OPEN_INSTALL_SCREEN)
        }
        val actions = mutableListOf<RepairAction>()
        val daemonBroken = state.daemonHashMatches == false ||
            state.daemonExecOk == false
        val daemonFileWrong = state.daemonContextOk == false ||
            state.daemonPermsOk == false
        if (daemonBroken) {
            actions += RepairAction.INSTALL_DAEMON
        } else if (daemonFileWrong) {
            actions += RepairAction.FIX_DAEMON_FILE
        }
        if (!state.isManager) {
            actions += if (state.rootShellOk) {
                RepairAction.CROWN_VIA_ROOT_SHELL
            } else {
                RepairAction.REBOOT_TO_CROWN
            }
        }
        if (actions.isEmpty()) {
            actions += RepairAction.NONE
        }
        return actions
    }
}
