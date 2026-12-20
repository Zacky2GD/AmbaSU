//! AmbaSU23: deterministic manager crowning.
//!
//! The kernel crowns the manager by APK signature (throne_tracker.c:
//! `is_manager_apk` compares the signing cert against the upstream
//! KernelSU-Next cert compiled into the LKM). AmbaSU is signed with a
//! different cert, so a kernel throne *search* can never crown it.
//! The crown only survives while `track_throne` takes its
//! "manager uid unchanged, skip search" path. Any invalidation
//! (package absent at an observation, uid change, or the cached-path
//! prune that skips crowning) leaves the manager permanently
//! uncrowned: no [ksu_driver] fd is installed into its process
//! (setuid_hook.c installs it only for the crowned uid), so the
//! manager reports "Not installed" and cannot even open a root shell
//! to repair itself. Recovery used to require installing the
//! original manager (whose cert the kernel accepts) and hoping the
//! reinstall reused its uid.
//!
//! ksud runs as root at boot regardless of manager state, and the
//! kernel exposes a root-only CHANGE_MANAGER_UID reboot-syscall
//! command (supercall.c). So ksud now crowns the manager itself:
//! it looks up the manager package uid, verifies the installed
//! manager APK carries the AmbaSU signing cert, and only then asks
//! the kernel to crown that uid. An APK with any other signature
//! (including the upstream manager, which the kernel crowns on its
//! own) is left untouched.

#[cfg(target_os = "android")]
use anyhow::{Context, Result};
#[cfg(target_os = "android")]
use log::{info, warn};
#[cfg(target_os = "android")]
use std::path::{Path, PathBuf};

#[cfg(target_os = "android")]
use crate::{apk_sign, ksucalls};

pub const MANAGER_PACKAGE: &str = "com.rifsxd.ksunext";

/// AmbaSU signing certificate (DER size + SHA-256 of the DER bytes).
/// Must stay in sync with the keystore that signs AmbaSU releases;
/// crowning refuses to run for any other signature.
pub const AMBASU_CERT_SIZE: u32 = 791;
pub const AMBASU_CERT_SHA256: &str =
    "631c8019594530c319e373df77aa35cbcef2bc94d89bfd80578a38c2ad1f8f1c";

#[cfg(target_os = "android")]
const PACKAGES_LIST: &str = "/data/system/packages.list";
#[cfg(target_os = "android")]
const DATA_APP: &str = "/data/app";
const PER_USER_RANGE: u32 = 100_000;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum SignatureState {
    Match,
    Mismatch,
    Unreadable,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum CrownAction {
    AlreadyCrowned,
    Crown,
    SkipNoPackage,
    SkipSignatureMismatch,
    SkipSignatureUnreadable,
}

/// Parse one `package uid ...` line set from packages.list.
/// Pure and unit-tested; malformed lines are skipped, never fatal.
pub fn parse_packages_list(content: &str, pkg: &str) -> Option<u32> {
    for line in content.lines() {
        let mut parts = line.split_whitespace();
        let (Some(name), Some(uid)) = (parts.next(), parts.next()) else {
            continue;
        };
        if name == pkg {
            return uid.parse::<u32>().ok();
        }
    }
    None
}

/// Pure crown decision. `current_appid` is the kernel's crowned
/// appid (already reduced mod PER_USER_RANGE), or None when the
/// kernel reports no valid manager.
pub fn decide_crown(
    current_appid: Option<u32>,
    pkg_uid: Option<u32>,
    signature: SignatureState,
) -> CrownAction {
    let Some(uid) = pkg_uid else {
        return CrownAction::SkipNoPackage;
    };
    if current_appid == Some(uid % PER_USER_RANGE) {
        return CrownAction::AlreadyCrowned;
    }
    match signature {
        SignatureState::Match => CrownAction::Crown,
        SignatureState::Mismatch => CrownAction::SkipSignatureMismatch,
        SignatureState::Unreadable => CrownAction::SkipSignatureUnreadable,
    }
}

/// Collect candidate base.apk paths for the manager package under
/// /data/app (both the legacy /data/app/<pkg>-<rand>/ layout and
/// the /data/app/~~<hash>==/<pkg>-<rand>/ layout).
#[cfg(target_os = "android")]
fn manager_apk_candidates() -> Vec<PathBuf> {
    fn scan_dir(dir: &Path, out: &mut Vec<PathBuf>, depth: u32) {
        let Ok(entries) = std::fs::read_dir(dir) else {
            return;
        };
        for entry in entries.flatten() {
            let path = entry.path();
            if !path.is_dir() {
                continue;
            }
            let name = entry.file_name().to_string_lossy().into_owned();
            if name.starts_with(&format!("{MANAGER_PACKAGE}-")) {
                let apk = path.join("base.apk");
                if apk.is_file() {
                    out.push(apk);
                }
            } else if depth > 0 {
                scan_dir(&path, out, depth - 1);
            }
        }
    }
    let mut out = Vec::new();
    scan_dir(Path::new(DATA_APP), &mut out, 1);
    out
}

#[cfg(target_os = "android")]
fn signature_state() -> SignatureState {
    let candidates = manager_apk_candidates();
    if candidates.is_empty() {
        return SignatureState::Unreadable;
    }
    let mut saw_mismatch = false;
    for apk in &candidates {
        match apk_sign::get_apk_signature(&apk.to_string_lossy()) {
            Ok((size, hash)) => {
                if size == AMBASU_CERT_SIZE && hash.eq_ignore_ascii_case(AMBASU_CERT_SHA256) {
                    return SignatureState::Match;
                }
                saw_mismatch = true;
            }
            Err(e) => {
                warn!("manager crown: cannot read signature of {apk:?}: {e:#}");
            }
        }
    }
    if saw_mismatch {
        SignatureState::Mismatch
    } else {
        SignatureState::Unreadable
    }
}

/// Crown the AmbaSU manager if the kernel has not. Never fails the
/// boot path: every outcome is logged and Ok(()) returned unless
/// the crown syscall itself errors after verification passed.
#[cfg(target_os = "android")]
pub fn crown_manager_if_needed(stage: &str) -> Result<()> {
    let content = std::fs::read_to_string(PACKAGES_LIST)
        .with_context(|| format!("read {PACKAGES_LIST}"))?;
    let pkg_uid = parse_packages_list(&content, MANAGER_PACKAGE);
    let current_appid = ksucalls::get_manager_appid();
    let signature = if pkg_uid.is_some() {
        signature_state()
    } else {
        SignatureState::Unreadable
    };

    match decide_crown(current_appid, pkg_uid, signature) {
        CrownAction::AlreadyCrowned => {
            info!("manager crown ({stage}): already crowned (appid={current_appid:?})");
            Ok(())
        }
        CrownAction::Crown => {
            let appid = pkg_uid.expect("decide_crown Crown implies uid") % PER_USER_RANGE;
            info!("manager crown ({stage}): crowning {MANAGER_PACKAGE} appid={appid}");
            ksucalls::set_manager_appid(appid)
                .with_context(|| format!("crown manager appid {appid}"))?;
            info!("manager crown ({stage}): crowned appid={appid}");
            Ok(())
        }
        CrownAction::SkipNoPackage => {
            warn!("manager crown ({stage}): {MANAGER_PACKAGE} not in packages.list, skip");
            Ok(())
        }
        CrownAction::SkipSignatureMismatch => {
            warn!(
                "manager crown ({stage}): installed manager APK is not AmbaSU-signed, \
                 leaving crowning to the kernel"
            );
            Ok(())
        }
        CrownAction::SkipSignatureUnreadable => {
            warn!("manager crown ({stage}): manager APK signature unreadable, skip");
            Ok(())
        }
    }
}

#[cfg(not(target_os = "android"))]
pub fn crown_manager_if_needed(_stage: &str) -> anyhow::Result<()> {
    anyhow::bail!("manager crowning is only available on Android")
}

#[cfg(test)]
mod tests {
    use super::*;

    const LIST: &str = "com.example.a 10123 0 /data/user/0/com.example.a\n\
                        com.rifsxd.ksunext 10245 0 /data/user/0/com.rifsxd.ksunext\n\
                        broken-line\n\
                        com.example.b notanumber 0 /x\n";

    #[test]
    fn parse_finds_manager_uid() {
        assert_eq!(parse_packages_list(LIST, MANAGER_PACKAGE), Some(10245));
    }

    #[test]
    fn parse_absent_package() {
        assert_eq!(parse_packages_list(LIST, "com.absent"), None);
        assert_eq!(parse_packages_list("", MANAGER_PACKAGE), None);
    }

    #[test]
    fn parse_bad_uid_is_none() {
        assert_eq!(parse_packages_list(LIST, "com.example.b"), None);
    }

    #[test]
    fn decide_already_crowned() {
        assert_eq!(
            decide_crown(Some(10245), Some(10245), SignatureState::Match),
            CrownAction::AlreadyCrowned
        );
        // secondary-user uid reduces to the same appid
        assert_eq!(
            decide_crown(Some(10245), Some(110245), SignatureState::Match),
            CrownAction::AlreadyCrowned
        );
    }

    #[test]
    fn decide_crowns_on_match_when_uncrowned() {
        assert_eq!(
            decide_crown(None, Some(10245), SignatureState::Match),
            CrownAction::Crown
        );
        assert_eq!(
            decide_crown(Some(10999), Some(10245), SignatureState::Match),
            CrownAction::Crown
        );
    }

    #[test]
    fn decide_skips_on_mismatch_and_unreadable() {
        assert_eq!(
            decide_crown(None, Some(10245), SignatureState::Mismatch),
            CrownAction::SkipSignatureMismatch
        );
        assert_eq!(
            decide_crown(None, Some(10245), SignatureState::Unreadable),
            CrownAction::SkipSignatureUnreadable
        );
    }

    #[test]
    fn decide_skips_without_package() {
        assert_eq!(
            decide_crown(None, None, SignatureState::Match),
            CrownAction::SkipNoPackage
        );
        assert_eq!(
            decide_crown(Some(10245), None, SignatureState::Match),
            CrownAction::SkipNoPackage
        );
    }
}
