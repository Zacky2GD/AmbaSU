package com.rifsxd.ksunext.ui.util

import android.content.Context
import com.rifsxd.ksunext.R

/** AmbaSU31: localized templates for LogTranslator (EN + ID resources). */
fun logTranslator(context: Context, names: Map<String, String>): LogTranslator =
    LogTranslator({ key, args ->
        val res = when (key) {
            "ambasu_log_boot_completed" -> R.string.ambasu_log_boot_completed
            "ambasu_log_boot_failed" -> R.string.ambasu_log_boot_failed
            "ambasu_log_boot_started" -> R.string.ambasu_log_boot_started
            "ambasu_log_config_updated" -> R.string.ambasu_log_config_updated
            "ambasu_log_crown" -> R.string.ambasu_log_crown
            "ambasu_log_denial_module" -> R.string.ambasu_log_denial_module
            "ambasu_log_denial_system" -> R.string.ambasu_log_denial_system
            "ambasu_log_diagnosis" -> R.string.ambasu_log_diagnosis
            "ambasu_log_diagnosis_none" -> R.string.ambasu_log_diagnosis_none
            "ambasu_log_except_chosen" -> R.string.ambasu_log_except_chosen
            "ambasu_log_guided_culprit" -> R.string.ambasu_log_guided_culprit
            "ambasu_log_guided_ok" -> R.string.ambasu_log_guided_ok
            "ambasu_log_guided_started" -> R.string.ambasu_log_guided_started
            "ambasu_log_guided_stopped" -> R.string.ambasu_log_guided_stopped
            "ambasu_log_guided_trial" -> R.string.ambasu_log_guided_trial
            "ambasu_log_keep_chosen" -> R.string.ambasu_log_keep_chosen
            "ambasu_log_marker" -> R.string.ambasu_log_marker
            "ambasu_log_mount_error" -> R.string.ambasu_log_mount_error
            "ambasu_log_mount_error_module" -> R.string.ambasu_log_mount_error_module
            "ambasu_log_mount_mode" -> R.string.ambasu_log_mount_mode
            "ambasu_log_mount_ok" -> R.string.ambasu_log_mount_ok
            "ambasu_log_mount_started" -> R.string.ambasu_log_mount_started
            "ambasu_log_protector_off" -> R.string.ambasu_log_protector_off
            "ambasu_log_rescue" -> R.string.ambasu_log_rescue
            "ambasu_log_safe_mode" -> R.string.ambasu_log_safe_mode
            "ambasu_log_safe_reboot" -> R.string.ambasu_log_safe_reboot
            "ambasu_log_script_exit" -> R.string.ambasu_log_script_exit
            "ambasu_log_script_hung" -> R.string.ambasu_log_script_hung
            "ambasu_log_script_killed" -> R.string.ambasu_log_script_killed
            "ambasu_log_script_ok" -> R.string.ambasu_log_script_ok
            "ambasu_log_script_started" -> R.string.ambasu_log_script_started
            "ambasu_log_snapshot_restored" -> R.string.ambasu_log_snapshot_restored
            "ambasu_log_snapshot_saved" -> R.string.ambasu_log_snapshot_saved
            "ambasu_log_stage_boot_completed" -> R.string.ambasu_log_stage_boot_completed
            "ambasu_log_stage_bootanim" -> R.string.ambasu_log_stage_bootanim
            "ambasu_log_stage_late_boot" -> R.string.ambasu_log_stage_late_boot
            "ambasu_log_stage_mount" -> R.string.ambasu_log_stage_mount
            "ambasu_log_stage_post_fs_data" -> R.string.ambasu_log_stage_post_fs_data
            "ambasu_log_stage_post_mount" -> R.string.ambasu_log_stage_post_mount
            "ambasu_log_stage_reached" -> R.string.ambasu_log_stage_reached
            "ambasu_log_stage_service" -> R.string.ambasu_log_stage_service
            "ambasu_log_stage_unknown" -> R.string.ambasu_log_stage_unknown
            "ambasu_log_stage_zygote" -> R.string.ambasu_log_stage_zygote
            "ambasu_log_suspect" -> R.string.ambasu_log_suspect
            "ambasu_log_targeted_chosen" -> R.string.ambasu_log_targeted_chosen
            "ambasu_log_targeted_confirmed" -> R.string.ambasu_log_targeted_confirmed
            "ambasu_log_targeted_failed" -> R.string.ambasu_log_targeted_failed
            "ambasu_log_trial_armed" -> R.string.ambasu_log_trial_armed
            "ambasu_log_trial_expired" -> R.string.ambasu_log_trial_expired
            "ambasu_log_watchdog" -> R.string.ambasu_log_watchdog
            "ambasu_log_watchdog_reboot" -> R.string.ambasu_log_watchdog_reboot
            else -> 0
        }
        if (res == 0) key else context.getString(res, *args.toTypedArray())
    }, names)
