//! Built-in module mounting engines (AmbaSU).
//!
//! KernelSU-Next removed built-in module mounting in favor of external
//! metamodules. This module restores two built-in engines and a persistent
//! mode switch:
//!
//! * `overlayfs` — overlay each partition with module dirs as lowerdirs.
//!   Upper/work dirs live in a sparse ext4 image under /data/adb/ksu
//!   (configurable size), falling back to plain dirs on /data, then to a
//!   read-only overlay.
//! * `magic` — classic magic mount (tmpfs skeleton + bind mounts).
//! * `metamodule` — defer to an external metamodule's metamount.sh
//!   (the pre-AmbaSU behavior).
//!
//! Precedence: an explicit mode in /data/adb/ksu/mount_mode always wins.
//! With no mode file, a present metamodule with metamount.sh keeps the old
//! behavior; otherwise the default is overlayfs.
//!
//! Safety: any engine failure is logged and boot continues with modules
//! simply not mounted. Safe mode (volume-key rescue) returns from
//! post-fs-data before mounting is ever reached.

use anyhow::{Context, Result, bail};
use log::{info, warn};
use rustix::fd::AsFd;
use rustix::fs::CWD;
use rustix::mount::*;
use std::collections::HashMap;
use std::path::{Path, PathBuf};
use std::process::Command;

use crate::{assets, defs, ksucalls, magic_mount, metamodule, utils};

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum MountMode {
    OverlayFs,
    Magic,
    Metamodule,
}

impl MountMode {
    pub fn as_str(self) -> &'static str {
        match self {
            Self::OverlayFs => "overlayfs",
            Self::Magic => "magic",
            Self::Metamodule => "metamodule",
        }
    }

    pub fn parse(s: &str) -> Option<Self> {
        match s.trim().to_ascii_lowercase().as_str() {
            "overlayfs" | "overlay" => Some(Self::OverlayFs),
            "magic" | "magic_mount" | "magic-mount" => Some(Self::Magic),
            "metamodule" | "meta" => Some(Self::Metamodule),
            _ => None,
        }
    }
}

/// Explicitly configured mode, if the mode file exists and parses.
pub fn configured_mode() -> Option<MountMode> {
    let content = std::fs::read_to_string(defs::MOUNT_MODE_FILE).ok()?;
    MountMode::parse(&content)
}

pub fn set_mode(mode: MountMode) -> Result<()> {
    utils::ensure_dir_exists(defs::WORKING_DIR)?;
    std::fs::write(defs::MOUNT_MODE_FILE, format!("{}\n", mode.as_str()))
        .with_context(|| "failed to write mount mode")?;
    info!("mount mode set to {}", mode.as_str());
    Ok(())
}

fn metamodule_mount_available() -> bool {
    metamodule::get_metamodule_path().is_some_and(|p| {
        !p.join(defs::DISABLE_FILE_NAME).exists()
            && p.join(defs::METAMODULE_MOUNT_SCRIPT).exists()
    })
}

/// Effective mode for this boot: explicit config wins; otherwise a present
/// metamodule keeps legacy behavior; otherwise overlayfs.
pub fn effective_mode() -> MountMode {
    if let Some(mode) = configured_mode() {
        return mode;
    }
    if metamodule_mount_available() {
        return MountMode::Metamodule;
    }
    MountMode::OverlayFs
}

pub fn overlay_img_size_mb() -> u64 {
    std::fs::read_to_string(defs::OVERLAY_IMG_SIZE_FILE)
        .ok()
        .and_then(|s| s.trim().parse::<u64>().ok())
        .filter(|&mb| mb >= 64)
        .unwrap_or(defs::DEFAULT_OVERLAY_IMG_SIZE_MB)
}

pub fn set_overlay_img_size_mb(mb: u64) -> Result<()> {
    if mb < 64 {
        bail!("overlay image size must be at least 64MB");
    }
    utils::ensure_dir_exists(defs::WORKING_DIR)?;
    std::fs::write(defs::OVERLAY_IMG_SIZE_FILE, format!("{mb}\n"))
        .with_context(|| "failed to write overlay image size")?;
    info!("overlay image size set to {mb}MB (applies next boot; existing image is resized)");
    Ok(())
}

// ---------------------------------------------------------------------------
// OverlayFS engine
// ---------------------------------------------------------------------------

fn mount_overlayfs(
    lower_dirs: &[String],
    lowest: &str,
    upperdir: Option<&Path>,
    workdir: Option<&Path>,
    dest: &Path,
) -> Result<()> {
    let lowerdir_config = lower_dirs
        .iter()
        .map(String::as_str)
        .chain(std::iter::once(lowest))
        .collect::<Vec<_>>()
        .join(":");
    info!(
        "mount overlayfs on {}, lowerdir={}, upperdir={:?}, workdir={:?}",
        dest.display(),
        lowerdir_config,
        upperdir,
        workdir
    );

    let upperdir = upperdir.filter(|p| p.exists()).map(|p| p.display().to_string());
    let workdir = workdir.filter(|p| p.exists()).map(|p| p.display().to_string());

    let result = (|| -> Result<()> {
        let fs = fsopen("overlay", FsOpenFlags::FSOPEN_CLOEXEC)?;
        let fs = fs.as_fd();
        fsconfig_set_string(fs, "lowerdir", &lowerdir_config)?;
        if let (Some(u), Some(w)) = (&upperdir, &workdir) {
            fsconfig_set_string(fs, "upperdir", u)?;
            fsconfig_set_string(fs, "workdir", w)?;
        }
        fsconfig_set_string(fs, "source", defs::KSU_OVERLAY_SOURCE)?;
        fsconfig_create(fs)?;
        let mount = fsmount(fs, FsMountFlags::FSMOUNT_CLOEXEC, MountAttrFlags::empty())?;
        move_mount(
            mount.as_fd(),
            "",
            CWD,
            dest,
            MoveMountFlags::MOVE_MOUNT_F_EMPTY_PATH,
        )?;
        Ok(())
    })();

    if let Err(e) = result {
        warn!("fsopen overlay mount failed: {e:#}, fallback to mount(2)");
        let mut data = format!("lowerdir={lowerdir_config}");
        if let (Some(u), Some(w)) = (&upperdir, &workdir) {
            data = format!("{data},upperdir={u},workdir={w}");
        }
        let data_c = std::ffi::CString::new(data)?;
        mount(
            defs::KSU_OVERLAY_SOURCE,
            dest,
            "overlay",
            MountFlags::empty(),
            Some(data_c.as_c_str()),
        )?;
    }
    Ok(())
}

fn bind_mount(from: &Path, to: &Path) -> Result<()> {
    let tree = open_tree(
        CWD,
        from,
        OpenTreeFlags::OPEN_TREE_CLOEXEC | OpenTreeFlags::OPEN_TREE_CLONE | OpenTreeFlags::AT_RECURSIVE,
    )?;
    move_mount(
        tree.as_fd(),
        "",
        CWD,
        to,
        MoveMountFlags::MOVE_MOUNT_F_EMPTY_PATH,
    )?;
    Ok(())
}

fn umount_dir(path: &Path) -> Result<()> {
    unmount(path, UnmountFlags::DETACH)
        .with_context(|| format!("failed to umount {}", path.display()))?;
    Ok(())
}

/// Mount points strictly below `root` (child mounts that the overlay would
/// otherwise shadow), deepest last after sorting.
fn child_mount_points(root: &str) -> Vec<String> {
    let Ok(content) = std::fs::read_to_string("/proc/self/mountinfo") else {
        return Vec::new();
    };
    let mut points: Vec<String> = content
        .lines()
        .filter_map(|line| line.split_whitespace().nth(4))
        .map(|p| p.replace("\\040", " "))
        .filter(|p| p.starts_with(root) && p.len() > root.len())
        .collect();
    points.sort();
    points.dedup();
    points
}

fn mount_overlay_child(
    mount_point: &str,
    relative: &str,
    module_roots: &[String],
    stock_root: &str,
) -> Result<()> {
    if !module_roots
        .iter()
        .any(|lower| Path::new(&format!("{lower}{relative}")).exists())
    {
        return bind_mount(Path::new(stock_root), Path::new(mount_point));
    }
    if !Path::new(stock_root).is_dir() {
        return Ok(());
    }
    let mut lower_dirs: Vec<String> = Vec::new();
    for lower in module_roots {
        let lower_dir = format!("{lower}{relative}");
        let path = Path::new(&lower_dir);
        if path.is_dir() {
            lower_dirs.push(lower_dir);
        } else if path.exists() {
            // stock child blocked by a module file
            return Ok(());
        }
    }
    if lower_dirs.is_empty() {
        return Ok(());
    }
    if let Err(e) = mount_overlayfs(&lower_dirs, stock_root, None, None, Path::new(mount_point)) {
        warn!("overlay child {mount_point} failed: {e:#}, fallback to bind mount");
        bind_mount(Path::new(stock_root), Path::new(mount_point))?;
    }
    Ok(())
}

fn mount_overlay_partition(
    partition: &str,
    lowerdirs: &[String],
    upper_root: Option<&Path>,
) -> Result<()> {
    if lowerdirs.is_empty() {
        return Ok(());
    }
    let root = format!("/{partition}");
    if Path::new(&root).read_link().is_ok() {
        info!("partition {root} is a symlink, skip separate overlay");
        return Ok(());
    }
    if !Path::new(&root).is_dir() {
        warn!("partition {root} does not exist, skip");
        return Ok(());
    }

    let (upperdir, workdir) = match upper_root {
        Some(base) => {
            let upper = base.join(partition).join("upperdir");
            let work = base.join(partition).join("workdir");
            let ok = utils::ensure_dir_exists(&upper).is_ok()
                && utils::ensure_dir_exists(&work).is_ok();
            if ok {
                (Some(upper), Some(work))
            } else {
                warn!("failed to prepare upper/work for {partition}, read-only overlay");
                (None, None)
            }
        }
        None => (None, None),
    };

    // Collect child mount points before covering the root.
    let children = child_mount_points(&root);

    std::env::set_current_dir(&root).with_context(|| format!("failed to chdir to {root}"))?;
    mount_overlayfs(lowerdirs, &root, upperdir.as_deref(), workdir.as_deref(), Path::new(&root))
        .with_context(|| format!("mount overlayfs for {root} failed"))?;

    for mount_point in &children {
        let relative = mount_point.replacen(&root, "", 1);
        let stock_root = format!(".{relative}");
        if !Path::new(&stock_root).exists() {
            continue;
        }
        if let Err(e) = mount_overlay_child(mount_point, &relative, lowerdirs, &stock_root) {
            warn!("failed to mount overlay child {mount_point}: {e:#}, reverting {root}");
            let _ = umount_dir(Path::new(&root));
            bail!(e);
        }
    }
    Ok(())
}

/// Prepare the overlay upper/work backing store. Prefers the sparse ext4
/// image (loop-mounted); falls back to plain dirs on /data; returns None for
/// a read-only overlay if both fail.
fn prepare_overlay_upper() -> Option<PathBuf> {
    match prepare_overlay_image() {
        Ok(base) => Some(base),
        Err(e) => {
            warn!("overlay image unavailable ({e:#}), using dirs on /data");
            let base = PathBuf::from(defs::OVERLAY_DIR);
            match utils::ensure_dir_exists(&base) {
                Ok(()) => Some(base),
                Err(e) => {
                    warn!("overlay dir unavailable ({e:#}), read-only overlay");
                    None
                }
            }
        }
    }
}

fn prepare_overlay_image() -> Result<PathBuf> {
    let img = Path::new(defs::OVERLAY_IMG_FILE);
    let mnt = Path::new(defs::OVERLAY_MNT_DIR);
    utils::ensure_dir_exists(mnt)?;

    // Already mounted from a previous stage? Reuse.
    if Path::new("/proc/self/mounts")
        .exists()
        && std::fs::read_to_string("/proc/self/mounts")
            .map(|m| m.contains(defs::OVERLAY_MNT_DIR.trim_end_matches('/')))
            .unwrap_or(false)
    {
        return Ok(mnt.to_path_buf());
    }

    let size_mb = overlay_img_size_mb();
    let want_bytes = size_mb * 1024 * 1024;
    let mut need_format = true;
    if img.exists() {
        let cur = img.metadata().map(|m| m.len()).unwrap_or(0);
        if cur == want_bytes {
            need_format = false;
        } else {
            info!("overlay image size {cur} != {want_bytes}, recreating");
        }
    }
    if need_format {
        let file = std::fs::File::create(img).with_context(|| "create overlay image")?;
        file.set_len(want_bytes).with_context(|| "size overlay image")?;
        drop(file);
        let status = Command::new(assets::BUSYBOX_PATH)
            .args(["mke2fs", "-t", "ext4", "-F", "-q", defs::OVERLAY_IMG_FILE])
            .status()
            .with_context(|| "run busybox mke2fs")?;
        if !status.success() {
            bail!("mke2fs failed: {status:?}");
        }
    }

    // Attach loop device via busybox losetup.
    let out = Command::new(assets::BUSYBOX_PATH)
        .args(["losetup", "-f", "--show", defs::OVERLAY_IMG_FILE])
        .output()
        .with_context(|| "run busybox losetup")?;
    if !out.status.success() {
        bail!("losetup failed: {}", String::from_utf8_lossy(&out.stderr));
    }
    let loop_dev = String::from_utf8_lossy(&out.stdout).trim().to_string();
    if loop_dev.is_empty() {
        bail!("losetup returned no device");
    }

    mount(
        loop_dev.as_str(),
        mnt,
        "ext4",
        MountFlags::empty(),
        None::<&std::ffi::CStr>,
    )
    .with_context(|| "mount overlay image")?;
    info!("overlay image mounted at {} ({size_mb}MB)", mnt.display());
    Ok(mnt.to_path_buf())
}

fn collect_lowerdirs(module_dir: &str) -> (Vec<String>, HashMap<String, Vec<String>>) {
    let partitions = ["vendor", "product", "system_ext", "odm", "oem"];
    let mut system_lowerdir: Vec<String> = Vec::new();
    let mut partition_lowerdir: HashMap<String, Vec<String>> = partitions
        .iter()
        .map(|p| ((*p).to_string(), Vec::new()))
        .collect();

    let Ok(dir) = std::fs::read_dir(module_dir) else {
        warn!("cannot read module dir {module_dir}");
        return (system_lowerdir, partition_lowerdir);
    };

    for entry in dir.flatten() {
        let module = entry.path();
        if !module.is_dir() {
            continue;
        }
        if module.join(defs::DISABLE_FILE_NAME).exists()
            || module.join(defs::REMOVE_FILE_NAME).exists()
        {
            info!("module {} disabled/removed, skip mount", module.display());
            continue;
        }
        if module.join(defs::SKIP_MOUNT_FILE_NAME).exists() {
            info!("module {} skip_mount, skip", module.display());
            continue;
        }
        // The metamodule itself never contributes mount dirs.
        if metamodule::get_metamodule_path().as_deref() == Some(module.as_path()) {
            continue;
        }
        let module_system = module.join("system");
        if module_system.is_dir() {
            system_lowerdir.push(module_system.display().to_string());
        }
        for part in &partitions {
            let part_path = module.join(part);
            if part_path.is_dir()
                && let Some(v) = partition_lowerdir.get_mut(*part)
            {
                v.push(part_path.display().to_string());
            }
        }
    }
    (system_lowerdir, partition_lowerdir)
}

fn mount_overlayfs_engine(module_dir: &str) -> Result<()> {
    let (system_lowerdir, partition_lowerdir) = collect_lowerdirs(module_dir);
    if system_lowerdir.is_empty() && partition_lowerdir.values().all(Vec::is_empty) {
        info!("no modules to mount (overlayfs), skipping");
        return Ok(());
    }
    let upper_root = prepare_overlay_upper();

    let mut mounted_any = false;
    if let Err(e) = mount_overlay_partition("system", &system_lowerdir, upper_root.as_deref()) {
        warn!("mount system overlay failed: {e:#}");
    } else if !system_lowerdir.is_empty() {
        mounted_any = true;
    }
    for (part, lowerdirs) in &partition_lowerdir {
        match mount_overlay_partition(part, lowerdirs, upper_root.as_deref()) {
            Ok(()) => {
                if !lowerdirs.is_empty() {
                    mounted_any = true;
                }
            }
            Err(e) => warn!("mount {part} overlay failed: {e:#}"),
        }
    }
    if mounted_any {
        ksucalls::report_module_mounted();
    }
    Ok(())
}

// ---------------------------------------------------------------------------
// Dispatcher
// ---------------------------------------------------------------------------

/// Mount modules according to the effective mode. Never propagates engine
/// failure as a boot failure: errors are logged and boot continues.
pub fn mount_modules(module_dir: &str) {
    let mode = effective_mode();
    info!("module mount mode: {}", mode.as_str());
    let result = match mode {
        MountMode::Metamodule => metamodule::exec_mount_script(module_dir),
        MountMode::OverlayFs => mount_overlayfs_engine(module_dir),
        MountMode::Magic => magic_mount::magic_mount().map(|()| {
            ksucalls::report_module_mounted();
        }),
    };
    if let Err(e) = result {
        warn!(
            "module mounting ({}) failed: {e:#}; continuing boot without module mounts",
            mode.as_str()
        );
    }
}
