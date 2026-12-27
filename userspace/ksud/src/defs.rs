#[cfg(target_os = "android")]
mod android {
    use const_format::concatcp;
    use std::time::Duration;

    pub const BOOT_STAGE_TIMEOUT: Duration = Duration::from_secs(35);
    pub const HOT_INSTALL_SCRIPT_TIMEOUT: Duration = Duration::from_secs(30);
    pub const EMULATED_SOFT_REBOOT_TIMEOUT: Duration = Duration::from_secs(5);
    pub const WAITSYS_READY_TIMEOUT: Duration = Duration::from_secs(2);
    pub const WAITSYS_STOP_TIMEOUT: Duration = Duration::from_secs(5);
    pub const BOOTLOG_TIMEOUT: &str = "30s";

    pub const ADB_DIR: &str = "/data/adb/";
    pub const WORKING_DIR: &str = concatcp!(ADB_DIR, "ksu/");
    pub const CACHE_DIR: &str = concatcp!(WORKING_DIR, "cache/");
    pub const BINARY_DIR: &str = concatcp!(WORKING_DIR, "bin/");
    pub const LIBRARY_DIR: &str = concatcp!(WORKING_DIR, "lib/");
    pub const LOG_DIR: &str = concatcp!(WORKING_DIR, "log/");
    pub const SULOGD_LOCK_PATH: &str = concatcp!(WORKING_DIR, "sulogd.lock");

    pub const PROFILE_DIR: &str = concatcp!(WORKING_DIR, "profile/");
    pub const PROFILE_SELINUX_DIR: &str = concatcp!(PROFILE_DIR, "selinux/");
    pub const PROFILE_TEMPLATE_DIR: &str = concatcp!(PROFILE_DIR, "templates/");

    pub const KSURC_PATH: &str = concatcp!(WORKING_DIR, ".ksurc");
    pub const DAEMON_PATH: &str = concatcp!(ADB_DIR, "ksud");
    pub const LIBADBROOT_PATH: &str = concatcp!(LIBRARY_DIR, "libadbroot.so");

    pub const DAEMON_LINK_PATH: &str = concatcp!(BINARY_DIR, "ksud");

    pub const MODULE_DIR: &str = concatcp!(ADB_DIR, "modules/");
    pub const MODULE_UPDATE_DIR: &str = concatcp!(ADB_DIR, "modules_update/");
    pub const METAMODULE_DIR: &str = concatcp!(ADB_DIR, "metamodule/");
    // Replaced module dirs are parked here until the next boot
    pub const HOT_INSTALL_TRASH_DIR: &str = concatcp!(WORKING_DIR, "hot_install_trash/");

    // Preferred first: /metadata/vold (root:root 0700) hides best and does not
    // bump /metadata's nlink; else /metadata/watchdog (like Magisk); else /metadata.
    pub const PREINIT_DIR_VOLD: &str = "/metadata/vold/ksu/";
    pub const PREINIT_DIR_WATCHDOG: &str = "/metadata/watchdog/ksu/";
    pub const PREINIT_DIR_DEFAULT: &str = "/metadata/ksu/";
    pub const METADATA_FILE_CON: &str = "u:object_r:metadata_file:s0";
    pub const VOLD_METADATA_FILE_CON: &str = "u:object_r:vold_metadata_file:s0";
    pub const MODULES_RC_FILE: &str = "modules.rc";
    pub const MODULES_RC_TMP_FILE: &str = ".modules.rc.tmp";
    // Module preinit dirs are synced to PREINIT_DIR_*/preinit/<id>/ and run by the kernel's runner
    pub const PREINIT_SUBDIR: &str = "preinit";
    pub const PREINIT_MANIFEST_FILE: &str = ".manifest";
    pub const PREINIT_BOOTCOUNT_FILE: &str = ".preinit_bootcount";
    pub const PREINIT_STATUS_PATH: &str = concatcp!(WORKING_DIR, "preinit_status");

    pub const MODULE_WEB_DIR: &str = "webroot";
    pub const MODULE_ACTION_SH: &str = "action.sh";
    pub const DISABLE_FILE_NAME: &str = "disable";
    pub const UPDATE_FILE_NAME: &str = "update";
    pub const REMOVE_FILE_NAME: &str = "remove";
    pub const MODULE_INIT_RC_DIR: &str = "initrc";
    pub const MODULE_PREINIT_DIR: &str = "preinit";
    pub const PREINIT_CONF: &str = "preinit.conf";
    // Written by installer.sh when customize.sh requests a hot install
    pub const HOT_INSTALL_MARKER: &str = ".ksu_hot_install";

    // Module config system
    pub const MODULE_CONFIG_DIR: &str = concatcp!(WORKING_DIR, "module_configs/");
    pub const PERSIST_CONFIG_NAME: &str = "persist.config";
    pub const TEMP_CONFIG_NAME: &str = "tmp.config";

    // Built-in module mounting (AmbaSU)
    pub const KSU_OVERLAY_SOURCE: &str = "KSU";
    pub const KSU_MOUNT_SOURCE: &str = "KSU";
    pub const SKIP_MOUNT_FILE_NAME: &str = "skip_mount";
    pub const MOUNT_MODE_FILE: &str = concatcp!(WORKING_DIR, "mount_mode");
    pub const OVERLAY_IMG_SIZE_FILE: &str = concatcp!(WORKING_DIR, "overlay_img_size");
    pub const OVERLAY_IMG_FILE: &str = concatcp!(WORKING_DIR, "overlay.img");
    pub const OVERLAY_MNT_DIR: &str = concatcp!(WORKING_DIR, "overlay_mnt/");
    pub const OVERLAY_DIR: &str = concatcp!(WORKING_DIR, "overlay/");
    pub const MAGIC_MOUNT_WORK_DIR: &str = concatcp!(WORKING_DIR, "magic_mount/");
    pub const DEFAULT_OVERLAY_IMG_SIZE_MB: u64 = 2048;

    // Built-in bootloop protector (AmbaSU29)
    pub const BOOT_PROTECTOR_CONF: &str = concatcp!(WORKING_DIR, "boot_protector.conf");
    pub const BOOT_PROTECTOR_STATE: &str = concatcp!(WORKING_DIR, "boot_protector.state");
    pub const BOOT_PROTECTOR_LOG: &str = concatcp!(WORKING_DIR, "boot_protector.log");
    pub const BOOT_PROTECTOR_INCIDENT: &str = concatcp!(WORKING_DIR, "boot_protector_incident.txt");
    pub const MODULE_HISTORY_LOG: &str = concatcp!(WORKING_DIR, "module_history.log");
    pub const TRIAL_MODULES_FILE: &str = concatcp!(WORKING_DIR, "trial_modules.txt");

    // Bootloop conclusion flow (AmbaSU30)
    pub const BOOT_PROTECTOR_INCIDENTS: &str =
        concatcp!(WORKING_DIR, "boot_protector_incidents.log");
    pub const GUIDED_REENABLE_FILE: &str = concatcp!(WORKING_DIR, "guided_reenable.txt");
    pub const MODULE_SNAPSHOT_FILE: &str = concatcp!(WORKING_DIR, "module_snapshot.txt");
    pub const BOOT_TIMES_FILE: &str = concatcp!(WORKING_DIR, "boot_times.log");

    // Log-driven dynamic diagnosis (AmbaSU31)
    pub const BOOT_EVIDENCE_FILE: &str = concatcp!(WORKING_DIR, "boot_evidence.log");
    pub const BOOT_EVIDENCE_PREV: &str = concatcp!(WORKING_DIR, "boot_evidence.prev.log");
    pub const BOOT_INCIDENT_EVIDENCE: &str =
        concatcp!(WORKING_DIR, "boot_incident_evidence.log");
    pub const BOOT_DIAGNOSIS_FILE: &str = concatcp!(WORKING_DIR, "boot_diagnosis.txt");
    pub const TARGETED_PLAN_FILE: &str = concatcp!(WORKING_DIR, "targeted_plan.txt");
    pub const SCRIPT_STDERR_DIR: &str = concatcp!(WORKING_DIR, "script_stderr/");

    // Metamodule support
    pub const METAMODULE_MOUNT_SCRIPT: &str = "metamount.sh";
    pub const METAMODULE_METAINSTALL_SCRIPT: &str = "metainstall.sh";
    pub const METAMODULE_METAUNINSTALL_SCRIPT: &str = "metauninstall.sh";

    pub const KSU_BACKUP_DIR: &str = WORKING_DIR;
    pub const KSU_BACKUP_FILE_PREFIX: &str = "ksun_backup_";
    pub const BACKUP_FILENAME: &str = "stock_image.sha1";
}

#[allow(unused)]
pub const VERSION_CODE: &str = include_str!(concat!(env!("OUT_DIR"), "/VERSION_CODE"));
pub const VERSION_NAME: &str = include_str!(concat!(env!("OUT_DIR"), "/VERSION_NAME"));
#[cfg(target_os = "android")]
pub const FULL_VERSION: &str = const_format::formatcp!(
    "{} (uapi: {})",
    VERSION_NAME,
    crate::ksu_uapi::KERNEL_SU_UAPI_VERSION
);

#[cfg(target_os = "android")]
pub use android::*;
