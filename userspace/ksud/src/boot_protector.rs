//! AmbaSU29: built-in bootloop protector.
//!
//! A boot marker is written at post-fs-data (before any module script or
//! mount runs) and cleared at boot-completed. A boot that never clears the
//! marker counts as failed; after `threshold` consecutive failures the
//! protector acts before module scripts run on the next boot: disable all
//! modules, disable only recently changed ones, or disable mounting.
//! A detached watchdog also catches a boot that hangs at the splash screen
//! without rebooting by itself: past `timeout` seconds without
//! sys.boot_completed=1 it records the failure and reboots.
//!
//! Everything here is fail-open: any error is logged and boot continues.
//! Pure parsing / decision logic is host-testable; file IO is Android-only.

use std::collections::BTreeSet;

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum ProtectorAction {
    All,
    NewOnly,
    Mount,
}

impl ProtectorAction {
    pub fn as_str(self) -> &'static str {
        match self {
            Self::All => "all",
            Self::NewOnly => "new",
            Self::Mount => "mount",
        }
    }

    pub fn parse(s: &str) -> Option<Self> {
        match s.trim().to_ascii_lowercase().as_str() {
            "all" => Some(Self::All),
            "new" | "new-only" | "new_only" => Some(Self::NewOnly),
            "mount" => Some(Self::Mount),
            _ => None,
        }
    }
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct ProtectorConfig {
    pub enabled: bool,
    pub threshold: u32,
    pub action: ProtectorAction,
    pub timeout_secs: u64,
    pub whitelist: Vec<String>,
    pub protect_lsposed: bool,
    pub protect_zygisk: bool,
}

impl Default for ProtectorConfig {
    fn default() -> Self {
        Self {
            enabled: true,
            threshold: 2,
            action: ProtectorAction::All,
            timeout_secs: 180,
            whitelist: Vec::new(),
            protect_lsposed: false,
            protect_zygisk: false,
        }
    }
}

fn parse_kv(content: &str) -> Vec<(String, String)> {
    content
        .lines()
        .filter_map(|line| {
            let line = line.trim();
            if line.is_empty() || line.starts_with('#') {
                return None;
            }
            let (k, v) = line.split_once('=')?;
            Some((k.trim().to_ascii_lowercase(), v.trim().to_string()))
        })
        .collect()
}

fn kv_get<'a>(pairs: &'a [(String, String)], key: &str) -> Option<&'a str> {
    pairs
        .iter()
        .rev()
        .find(|(k, _)| k == key)
        .map(|(_, v)| v.as_str())
}

fn parse_bool(s: &str) -> Option<bool> {
    match s.trim().to_ascii_lowercase().as_str() {
        "1" | "true" | "yes" | "on" => Some(true),
        "0" | "false" | "no" | "off" => Some(false),
        _ => None,
    }
}

impl ProtectorConfig {
    pub fn parse(content: &str) -> Self {
        let mut cfg = Self::default();
        let pairs = parse_kv(content);
        if let Some(v) = kv_get(&pairs, "enabled").and_then(parse_bool) {
            cfg.enabled = v;
        }
        if let Some(v) = kv_get(&pairs, "threshold").and_then(|s| s.parse::<u32>().ok()) {
            cfg.threshold = v.clamp(1, 5);
        }
        if let Some(v) = kv_get(&pairs, "action").and_then(ProtectorAction::parse) {
            cfg.action = v;
        }
        if let Some(v) = kv_get(&pairs, "timeout").and_then(|s| s.parse::<u64>().ok()) {
            cfg.timeout_secs = v.clamp(30, 900);
        }
        if let Some(v) = kv_get(&pairs, "whitelist") {
            cfg.whitelist = v
                .split(',')
                .map(|s| s.trim().to_string())
                .filter(|s| !s.is_empty())
                .collect();
        }
        if let Some(v) = kv_get(&pairs, "protect_lsposed").and_then(parse_bool) {
            cfg.protect_lsposed = v;
        }
        if let Some(v) = kv_get(&pairs, "protect_zygisk").and_then(parse_bool) {
            cfg.protect_zygisk = v;
        }
        cfg
    }

    pub fn serialize(&self) -> String {
        format!(
            "# AmbaSU bootloop protector config\n\
             enabled={}\nthreshold={}\naction={}\ntimeout={}\nwhitelist={}\n\
             protect_lsposed={}\nprotect_zygisk={}\n",
            u8::from(self.enabled),
            self.threshold,
            self.action.as_str(),
            self.timeout_secs,
            self.whitelist.join(","),
            u8::from(self.protect_lsposed),
            u8::from(self.protect_zygisk),
        )
    }

    /// Modules the protector must never disable.
    pub fn is_protected(&self, id: &str) -> bool {
        let lower = id.to_ascii_lowercase();
        // Another bootloop protector is never the thing to disable.
        if lower.contains("bootloop") {
            return true;
        }
        if self.whitelist.iter().any(|w| w == id) {
            return true;
        }
        if self.protect_lsposed && lower.contains("lsposed") {
            return true;
        }
        if self.protect_zygisk && lower.contains("zygisk") {
            return true;
        }
        false
    }
}

#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
pub struct ProtectorState {
    pub failed: u32,
    pub pending: bool,
    pub pending_since: u64,
    pub last_good: u64,
    pub rescue_pending: bool,
}

impl ProtectorState {
    pub fn parse(content: &str) -> Self {
        let pairs = parse_kv(content);
        let num = |key: &str| {
            kv_get(&pairs, key)
                .and_then(|s| s.parse::<u64>().ok())
                .unwrap_or(0)
        };
        Self {
            failed: u32::try_from(num("failed")).unwrap_or(0),
            pending: kv_get(&pairs, "pending").and_then(parse_bool).unwrap_or(false),
            pending_since: num("pending_since"),
            last_good: num("last_good"),
            rescue_pending: kv_get(&pairs, "rescue_pending")
                .and_then(parse_bool)
                .unwrap_or(false),
        }
    }

    pub fn serialize(&self) -> String {
        format!(
            "failed={}\npending={}\npending_since={}\nlast_good={}\nrescue_pending={}\n",
            self.failed,
            u8::from(self.pending),
            self.pending_since,
            self.last_good,
            u8::from(self.rescue_pending),
        )
    }
}

/// One installed module as the protector sees it.
#[derive(Clone, Debug)]
pub struct ModuleSnapshot {
    pub id: String,
    pub enabled: bool,
    /// module.prop mtime (epoch secs), 0 when unknown.
    pub prop_mtime: u64,
}

/// One module-history line: `epoch id event`.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct HistoryEvent {
    pub epoch: u64,
    pub id: String,
    pub event: String,
}

pub fn parse_history(content: &str) -> Vec<HistoryEvent> {
    content
        .lines()
        .filter_map(|line| {
            let mut parts = line.split_whitespace();
            let epoch = parts.next()?.parse::<u64>().ok()?;
            let id = parts.next()?.to_string();
            let event = parts.next()?.to_string();
            Some(HistoryEvent { epoch, id, event })
        })
        .collect()
}

/// Modules changed since the last good boot: enabled in history after
/// `last_good`, or module.prop touched after `last_good` (fresh install /
/// update that never went through an enable toggle).
pub fn recently_changed(
    modules: &[ModuleSnapshot],
    history: &[HistoryEvent],
    last_good: u64,
) -> BTreeSet<String> {
    let mut changed = BTreeSet::new();
    if last_good == 0 {
        return changed;
    }
    for ev in history {
        if ev.epoch > last_good && (ev.event == "enable" || ev.event == "install") {
            changed.insert(ev.id.clone());
        }
    }
    for m in modules {
        if m.prop_mtime > last_good {
            changed.insert(m.id.clone());
        }
    }
    changed
}

/// Which enabled modules the configured action would disable right now.
/// Returns (ids, fell_back_to_all). Mount action disables nothing.
pub fn select_to_disable(
    cfg: &ProtectorConfig,
    modules: &[ModuleSnapshot],
    history: &[HistoryEvent],
    last_good: u64,
) -> (Vec<String>, bool) {
    if cfg.action == ProtectorAction::Mount {
        return (Vec::new(), false);
    }
    let candidates: Vec<&ModuleSnapshot> = modules
        .iter()
        .filter(|m| m.enabled && !cfg.is_protected(&m.id))
        .collect();
    if cfg.action == ProtectorAction::NewOnly {
        let changed = recently_changed(modules, history, last_good);
        let picked: Vec<String> = candidates
            .iter()
            .filter(|m| changed.contains(&m.id))
            .map(|m| m.id.clone())
            .collect();
        if !picked.is_empty() {
            return (picked, false);
        }
        // Nothing identifiable as new: a rescue that disables nothing is
        // not a rescue, so fall back to all (and say so in the incident).
        return (
            candidates.iter().map(|m| m.id.clone()).collect(),
            true,
        );
    }
    (candidates.iter().map(|m| m.id.clone()).collect(), false)
}

/// Trial modules run for exactly one boot: armed -> active at the next
/// post-fs-data, active -> disabled + removed at the one after.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum TrialState {
    Armed,
    Active,
}

pub fn parse_trials(content: &str) -> Vec<(String, TrialState)> {
    content
        .lines()
        .filter_map(|line| {
            let (id, state) = line.trim().split_once(char::is_whitespace)?;
            let state = match state.trim() {
                "armed" => TrialState::Armed,
                "active" => TrialState::Active,
                _ => return None,
            };
            Some((id.trim().to_string(), state))
        })
        .collect()
}

pub fn serialize_trials(trials: &[(String, TrialState)]) -> String {
    trials
        .iter()
        .map(|(id, state)| {
            format!(
                "{id} {}\n",
                match state {
                    TrialState::Armed => "armed",
                    TrialState::Active => "active",
                }
            )
        })
        .collect()
}

/// Advance trials for this boot. Returns (remaining, ids_to_disable_now).
pub fn advance_trials(
    trials: &[(String, TrialState)],
) -> (Vec<(String, TrialState)>, Vec<String>) {
    let mut remaining = Vec::new();
    let mut disable = Vec::new();
    for (id, state) in trials {
        match state {
            TrialState::Armed => remaining.push((id.clone(), TrialState::Active)),
            TrialState::Active => disable.push(id.clone()),
        }
    }
    (remaining, disable)
}

// ---- AmbaSU30: bootloop conclusion flow (pure logic) ----

/// One past rescue, as stored in the incident history log.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct IncidentRecord {
    pub epoch: u64,
    pub action: String,
    pub failed: u32,
    pub disabled: Vec<String>,
    pub fell_back: bool,
    pub mount_from: String,
    pub mount_to: String,
    pub reason: String,
    pub suspect: String,
}

pub fn serialize_incident_line(r: &IncidentRecord) -> String {
    let dash = |s: &str| if s.is_empty() { "-".to_string() } else { s.to_string() };
    format!(
        "{} {} {} {} {} {} {} {} {}\n",
        r.epoch,
        dash(&r.action),
        r.failed,
        u8::from(r.fell_back),
        dash(&r.mount_from),
        dash(&r.mount_to),
        dash(&r.reason),
        dash(&r.suspect),
        if r.disabled.is_empty() {
            "-".to_string()
        } else {
            r.disabled.join(",")
        },
    )
}

pub fn parse_incidents(content: &str) -> Vec<IncidentRecord> {
    content
        .lines()
        .filter_map(|line| {
            let p: Vec<&str> = line.split_whitespace().collect();
            if p.len() < 9 {
                return None;
            }
            let undash = |s: &str| if s == "-" { String::new() } else { s.to_string() };
            Some(IncidentRecord {
                epoch: p[0].parse().ok()?,
                action: undash(p[1]),
                failed: p[2].parse().unwrap_or(0),
                fell_back: p[3] == "1",
                mount_from: undash(p[4]),
                mount_to: undash(p[5]),
                reason: undash(p[6]),
                suspect: undash(p[7]),
                disabled: if p[8] == "-" {
                    Vec::new()
                } else {
                    p[8].split(',').map(str::to_string).collect()
                },
            })
        })
        .collect()
}

/// Most likely culprit among the disabled set: the module most recently
/// enabled/installed before the incident, else the freshest module.prop.
pub fn suspect_module(
    disabled: &[String],
    modules: &[ModuleSnapshot],
    history: &[HistoryEvent],
    incident_epoch: u64,
) -> Option<String> {
    let mut best: Option<(u64, &str)> = None;
    for ev in history {
        if ev.epoch <= incident_epoch
            && (ev.event == "enable" || ev.event == "install" || ev.event == "trial")
            && disabled.iter().any(|d| d == &ev.id)
            && best.is_none_or(|(epoch, _)| ev.epoch >= epoch)
        {
            best = Some((ev.epoch, &ev.id));
        }
    }
    if let Some((_, id)) = best {
        return Some(id.to_string());
    }
    modules
        .iter()
        .filter(|m| m.prop_mtime > 0 && disabled.iter().any(|d| d == &m.id))
        .max_by_key(|m| m.prop_mtime)
        .map(|m| m.id.clone())
}

/// Guided one-by-one re-enable after a rescue. Persisted across reboots:
/// `current` is the module trialing this boot; a completed boot verdicts
/// it ok, a failed boot verdicts it culprit (see on_post_fs_data).
#[derive(Clone, Debug, Default, PartialEq, Eq)]
pub struct GuidedState {
    pub incident_epoch: u64,
    pub plan: String,
    pub queue: Vec<String>,
    pub current: String,
    pub verdicts: Vec<(String, String)>,
}

impl GuidedState {
    pub fn start(incident_epoch: u64, queue: Vec<String>) -> Self {
        Self {
            incident_epoch,
            plan: "guided".to_string(),
            queue,
            current: String::new(),
            verdicts: Vec::new(),
        }
    }

    pub fn is_active(&self) -> bool {
        self.plan == "guided" && (!self.queue.is_empty() || !self.current.is_empty())
    }

    /// Next module to trial. Idempotent while one is already trialing.
    pub fn next_candidate(&mut self) -> Option<String> {
        if !self.current.is_empty() {
            return Some(self.current.clone());
        }
        if self.queue.is_empty() {
            return None;
        }
        self.current = self.queue.remove(0);
        Some(self.current.clone())
    }

    fn verdict(&mut self, verdict: &str) -> Option<String> {
        if self.current.is_empty() {
            return None;
        }
        let id = std::mem::take(&mut self.current);
        self.queue.retain(|q| q != &id);
        self.verdicts.retain(|(v, _)| v != &id);
        self.verdicts.push((id.clone(), verdict.to_string()));
        Some(id)
    }

    pub fn verdict_ok(&mut self) -> Option<String> {
        self.verdict("ok")
    }

    pub fn verdict_culprit(&mut self) -> Option<String> {
        self.verdict("culprit")
    }

    pub fn parse(content: &str) -> Self {
        let pairs = parse_kv(content);
        Self {
            incident_epoch: kv_get(&pairs, "incident")
                .and_then(|s| s.parse().ok())
                .unwrap_or(0),
            plan: kv_get(&pairs, "plan").unwrap_or_default().to_string(),
            queue: kv_get(&pairs, "queue")
                .unwrap_or_default()
                .split(',')
                .map(str::trim)
                .filter(|s| !s.is_empty())
                .map(str::to_string)
                .collect(),
            current: kv_get(&pairs, "current").unwrap_or_default().to_string(),
            verdicts: kv_get(&pairs, "verdicts")
                .unwrap_or_default()
                .split(',')
                .filter_map(|pair| {
                    let (id, verdict) = pair.split_once(':')?;
                    if id.is_empty() || verdict.is_empty() {
                        None
                    } else {
                        Some((id.to_string(), verdict.to_string()))
                    }
                })
                .collect(),
        }
    }

    pub fn serialize(&self) -> String {
        format!(
            "incident={}\nplan={}\nqueue={}\ncurrent={}\nverdicts={}\n",
            self.incident_epoch,
            self.plan,
            self.queue.join(","),
            self.current,
            self.verdicts
                .iter()
                .map(|(id, v)| format!("{id}:{v}"))
                .collect::<Vec<_>>()
                .join(","),
        )
    }
}

/// Last-known-good module state snapshot (restore point).
#[derive(Clone, Debug, Default, PartialEq, Eq)]
pub struct ModuleSnapshotFile {
    pub epoch: u64,
    pub mount: String,
    pub modules: Vec<(String, bool)>,
}

impl ModuleSnapshotFile {
    pub fn parse(content: &str) -> Self {
        let mut snap = Self::default();
        for line in content.lines() {
            let line = line.trim();
            if let Some(v) = line.strip_prefix("epoch=") {
                snap.epoch = v.trim().parse().unwrap_or(0);
            } else if let Some(v) = line.strip_prefix("mount=") {
                snap.mount = v.trim().to_string();
            } else if let Some((id, state)) = line.split_once(char::is_whitespace) {
                let id = id.trim();
                if !id.is_empty() {
                    snap.modules
                        .push((id.to_string(), state.trim() == "1"));
                }
            }
        }
        snap
    }

    pub fn serialize(&self) -> String {
        let mut out = format!("epoch={}\nmount={}\n", self.epoch, self.mount);
        for (id, enabled) in &self.modules {
            out.push_str(&format!("{id} {}\n", u8::from(*enabled)));
        }
        out
    }
}

/// What restoring a snapshot changes: (enable, disable), installed only.
pub fn restore_plan(
    snapshot: &ModuleSnapshotFile,
    modules: &[ModuleSnapshot],
) -> (Vec<String>, Vec<String>) {
    let mut enable = Vec::new();
    let mut disable = Vec::new();
    for (id, want_enabled) in &snapshot.modules {
        if let Some(current) = modules.iter().find(|m| &m.id == id) {
            if *want_enabled && !current.enabled {
                enable.push(id.clone());
            } else if !*want_enabled && current.enabled {
                disable.push(id.clone());
            }
        }
    }
    (enable, disable)
}

/// Boot durations log: `epoch duration_secs` per completed boot.
pub fn parse_boot_times(content: &str) -> Vec<(u64, u64)> {
    content
        .lines()
        .filter_map(|line| {
            let mut parts = line.split_whitespace();
            Some((
                parts.next()?.parse::<u64>().ok()?,
                parts.next()?.parse::<u64>().ok()?,
            ))
        })
        .collect()
}

pub fn trim_boot_times(times: &[(u64, u64)], keep: usize) -> Vec<(u64, u64)> {
    let start = times.len().saturating_sub(keep);
    times[start..].to_vec()
}

/// Culprit leaderboard: incident suspects + guided culprit verdicts.
pub fn culprit_stats(
    incidents: &[IncidentRecord],
    extra_culprits: &[String],
) -> Vec<(String, u32)> {
    let mut counts: Vec<(String, u32)> = Vec::new();
    let mut bump = |id: &str| {
        if id.is_empty() {
            return;
        }
        if let Some(entry) = counts.iter_mut().find(|(name, _)| name == id) {
            entry.1 += 1;
        } else {
            counts.push((id.to_string(), 1));
        }
    };
    for incident in incidents {
        bump(&incident.suspect);
    }
    for id in extra_culprits {
        bump(id);
    }
    counts.sort_by(|a, b| b.1.cmp(&a.1).then_with(|| a.0.cmp(&b.0)));
    counts
}


// ---- AmbaSU31: log-driven dynamic diagnosis (pure logic) ----

/// One line of per-boot evidence: `epoch kind module stage detail...`.
/// Kinds: boot, script-start, script-end, script-timeout, mount-start,
/// mount-end, mount-error, watchdog, stage. Module/stage are "-" when n/a.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct EvidenceEvent {
    pub epoch: u64,
    pub kind: String,
    pub module: String,
    pub stage: String,
    pub detail: String,
}

pub fn sanitize_detail(detail: &str) -> String {
    detail
        .chars()
        .map(|c| if c.is_control() { ' ' } else { c })
        .collect::<String>()
        .split_whitespace()
        .collect::<Vec<_>>()
        .join(" ")
        .chars()
        .take(240)
        .collect()
}

pub fn serialize_evidence(e: &EvidenceEvent) -> String {
    fn dash(s: &str) -> &str { if s.is_empty() { "-" } else { s } }
    let detail = sanitize_detail(&e.detail);
    if detail.is_empty() {
        format!("{} {} {} {}\n", e.epoch, e.kind, dash(&e.module), dash(&e.stage))
    } else {
        format!(
            "{} {} {} {} {}\n",
            e.epoch,
            e.kind,
            dash(&e.module),
            dash(&e.stage),
            detail
        )
    }
}

pub fn parse_evidence(content: &str) -> Vec<EvidenceEvent> {
    content
        .lines()
        .filter_map(|line| {
            let mut parts = line.splitn(5, ' ');
            let epoch = parts.next()?.parse::<u64>().ok()?;
            let kind = parts.next()?.to_string();
            let undash = |s: &str| if s == "-" { String::new() } else { s.to_string() };
            let module = undash(parts.next()?);
            let stage = undash(parts.next()?);
            let detail = parts.next().unwrap_or_default().to_string();
            Some(EvidenceEvent { epoch, kind, module, stage, detail })
        })
        .collect()
}

/// Count SELinux denials per module from raw log text. A denial counts
/// for a module only when the line mentions its module path or id, so we
/// never blame a module for unrelated system denials.
/// Returns (id, count, first sample line).
pub fn count_denials(content: &str, ids: &[String]) -> Vec<(String, u32, String)> {
    let mut out: Vec<(String, u32, String)> = Vec::new();
    for line in content.lines() {
        let lower = line.to_ascii_lowercase();
        if !lower.contains("avc:") || !lower.contains("denied") {
            continue;
        }
        for id in ids {
            if line.contains(&format!("/modules/{id}/"))
                || line.contains(&format!("/modules/{id} "))
                || line.contains(&format!("scontext=u:r:{id}"))
            {
                if let Some(entry) = out.iter_mut().find(|(name, _, _)| name == id) {
                    entry.1 += 1;
                } else {
                    out.push((id.clone(), 1, sanitize_detail(line)));
                }
            }
        }
    }
    out
}

/// One ranked suspect with machine-readable evidence reasons.
/// Reason format `code:arg` — the manager renders localized human text.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct SuspectDiagnosis {
    pub id: String,
    pub score: i32,
    pub reasons: Vec<String>,
    pub quote: String,
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Diagnosis {
    /// "high" | "medium" | "low" | "none"
    pub confidence: String,
    pub suspects: Vec<SuspectDiagnosis>,
    pub hung_stage: String,
    pub mount_error: String,
}

pub struct DiagnosisInput<'a> {
    pub evidence: &'a [EvidenceEvent],
    /// Modules in scope (incident disabled set, or enabled set).
    pub candidates: &'a [String],
    pub modules: &'a [ModuleSnapshot],
    pub history: &'a [HistoryEvent],
    pub last_good: u64,
    pub incident_epoch: u64,
    /// (id, denial count, sample line)
    pub denials: &'a [(String, u32, String)],
    /// (id, stderr tail line, stderr error-ish line count)
    pub stderr: &'a [(String, String, u32)],
    pub guided_culprits: &'a [String],
}

fn detail_num(detail: &str, key: &str) -> Option<i64> {
    detail.split_whitespace().find_map(|tok| {
        tok.strip_prefix(key)
            .and_then(|v| v.strip_prefix('='))
            .and_then(|v| v.parse::<i64>().ok())
    })
}

/// Rank suspects from log evidence. Hung waited-stage script is the
/// strongest signal (the 2026-12-20 injector pattern); recency alone is
/// weak and never yields high confidence by itself.
pub fn diagnose(input: &DiagnosisInput) -> Diagnosis {
    let mut suspects: Vec<SuspectDiagnosis> = input
        .candidates
        .iter()
        .map(|id| SuspectDiagnosis {
            id: id.clone(),
            score: 0,
            reasons: Vec::new(),
            quote: String::new(),
        })
        .collect();
    let mut hung_stage = String::new();
    let mut mount_error = String::new();

    let bump = |suspects: &mut Vec<SuspectDiagnosis>, id: &str, score: i32, reason: String| {
        if let Some(s) = suspects.iter_mut().find(|s| s.id == id) {
            s.score += score;
            if !s.reasons.contains(&reason) {
                s.reasons.push(reason);
            }
        }
    };

    // Script trace: start without matching end on a waited stage = hung.
    // service/boot-completed are NoWait; a missing end there is weak
    // (daemon launchers legitimately keep running), so it only counts
    // when it is the last script event of the failed boot.
    let last_script_idx = input
        .evidence
        .iter()
        .rposition(|e| e.kind.starts_with("script-"));
    for (idx, e) in input.evidence.iter().enumerate() {
        match e.kind.as_str() {
            "script-start" => {
                let ended = input.evidence[idx + 1..].iter().any(|later| {
                    later.module == e.module
                        && later.stage == e.stage
                        && (later.kind == "script-end" || later.kind == "script-timeout")
                });
                if !ended {
                    let waited = matches!(e.stage.as_str(), "post-fs-data" | "post-mount");
                    if waited {
                        bump(&mut suspects, &e.module, 100, format!("hung:{}", e.stage));
                        if hung_stage.is_empty() {
                            hung_stage = e.stage.clone();
                        }
                    } else if Some(idx) == last_script_idx {
                        bump(
                            &mut suspects,
                            &e.module,
                            35,
                            format!("last-running:{}", e.stage),
                        );
                    }
                }
            }
            "script-timeout" => {
                let dur = detail_num(&e.detail, "dur").unwrap_or(0);
                bump(
                    &mut suspects,
                    &e.module,
                    90,
                    format!("timeout:{}:{}", e.stage, dur),
                );
                if hung_stage.is_empty() {
                    hung_stage = e.stage.clone();
                }
            }
            "script-end" => {
                let dur = detail_num(&e.detail, "dur").unwrap_or(0);
                let status = detail_num(&e.detail, "status").unwrap_or(0);
                if status != 0 {
                    bump(
                        &mut suspects,
                        &e.module,
                        40,
                        format!("exit:{}:{}", e.stage, status),
                    );
                } else if dur >= 30 {
                    bump(
                        &mut suspects,
                        &e.module,
                        15,
                        format!("slow:{}:{}", e.stage, dur),
                    );
                }
            }
            "mount-error" => {
                if mount_error.is_empty() {
                    mount_error = sanitize_detail(&e.detail);
                }
                if !e.module.is_empty() {
                    bump(&mut suspects, &e.module, 60, "mount-error".to_string());
                    if let Some(s) = suspects.iter_mut().find(|s| s.id == e.module) {
                        if s.quote.is_empty() {
                            s.quote = sanitize_detail(&e.detail);
                        }
                    }
                }
            }
            "watchdog" => {
                if hung_stage.is_empty() && !e.stage.is_empty() {
                    hung_stage = e.stage.clone();
                }
            }
            _ => {}
        }
    }

    for (id, count, sample) in input.denials {
        if *count >= 3 {
            let score = 20 + (*count).min(40) as i32;
            bump(&mut suspects, id, score, format!("denials:{count}"));
            if let Some(s) = suspects.iter_mut().find(|s| &s.id == id) {
                if s.quote.is_empty() {
                    s.quote = sample.clone();
                }
            }
        } else if *count > 0 {
            bump(&mut suspects, id, 8, format!("denials:{count}"));
        }
    }

    for (id, tail, err_lines) in input.stderr {
        if *err_lines >= 3 {
            bump(
                &mut suspects,
                id,
                15,
                format!("stderr:{err_lines}"),
            );
            if let Some(s) = suspects.iter_mut().find(|s| &s.id == id) {
                if s.quote.is_empty() && !tail.is_empty() {
                    s.quote = tail.clone();
                }
            }
        }
    }

    // Recency: changed since last good boot (weak, tie-breaker grade).
    let changed = recently_changed(input.modules, input.history, input.last_good);
    for id in &changed {
        bump(&mut suspects, id, 25, "recent".to_string());
    }
    // Freshest single change gets a small extra nudge (v30 suspect logic).
    // Freshest only counts when it actually changed since the last good
    // boot; an old module.prop mtime is not evidence.
    if let Some(suspect) = suspect_module(
        input.candidates,
        input.modules,
        input.history,
        input.incident_epoch,
    ) {
        if changed.contains(&suspect) {
            bump(&mut suspects, &suspect, 10, "freshest".to_string());
        }
    }

    for id in input.guided_culprits {
        bump(&mut suspects, id, 200, "guided-culprit".to_string());
    }

    suspects.retain(|s| s.score > 0);
    suspects.sort_by(|a, b| b.score.cmp(&a.score).then_with(|| a.id.cmp(&b.id)));

    let confidence = match suspects.first() {
        None => "none",
        Some(top) => {
            let second = suspects.get(1).map_or(0, |s| s.score);
            if top.score >= 80 && top.score - second >= 30 {
                "high"
            } else if top.score >= 40 {
                "medium"
            } else {
                "low"
            }
        }
    }
    .to_string();

    Diagnosis { confidence, suspects, hung_stage, mount_error }
}

/// Targeted plan chosen from the conclusion: keep `targets` disabled,
/// everything else from the incident comes back. Outcome is recorded
/// after the next boot (confirmed = booted fine, failed = looped again).
#[derive(Clone, Debug, Default, PartialEq, Eq)]
pub struct TargetedPlan {
    pub epoch: u64,
    pub incident_epoch: u64,
    pub targets: Vec<String>,
    /// "pending" | "confirmed" | "failed" | ""
    pub status: String,
}

impl TargetedPlan {
    pub fn parse(content: &str) -> Self {
        let pairs = parse_kv(content);
        Self {
            epoch: kv_get(&pairs, "epoch").and_then(|s| s.parse().ok()).unwrap_or(0),
            incident_epoch: kv_get(&pairs, "incident")
                .and_then(|s| s.parse().ok())
                .unwrap_or(0),
            targets: kv_get(&pairs, "targets")
                .unwrap_or_default()
                .split(',')
                .map(str::trim)
                .filter(|s| !s.is_empty())
                .map(str::to_string)
                .collect(),
            status: kv_get(&pairs, "status").unwrap_or_default().to_string(),
        }
    }

    pub fn serialize(&self) -> String {
        format!(
            "epoch={}\nincident={}\ntargets={}\nstatus={}\n",
            self.epoch,
            self.incident_epoch,
            self.targets.join(","),
            self.status
        )
    }
}

/// Which modules a targeted plan re-enables: incident disabled minus
/// targets (targets stay disabled). Pure, for host tests.
pub fn targeted_reenable(incident_disabled: &[String], targets: &[String]) -> Vec<String> {
    incident_disabled
        .iter()
        .filter(|id| !targets.contains(id))
        .cloned()
        .collect()
}


#[cfg(target_os = "android")]
pub use android::*;

#[cfg(target_os = "android")]
mod android {
    use super::{
        Diagnosis, DiagnosisInput, EvidenceEvent, GuidedState, HistoryEvent, IncidentRecord,
        ModuleSnapshot, ModuleSnapshotFile, ProtectorAction, ProtectorConfig, ProtectorState,
        TargetedPlan, TrialState, advance_trials, count_denials, culprit_stats, diagnose,
        parse_boot_times, parse_evidence, parse_history, parse_incidents, parse_trials,
        restore_plan, sanitize_detail, select_to_disable, serialize_evidence,
        serialize_incident_line, serialize_trials, suspect_module, targeted_reenable,
        trim_boot_times,
    };
    use crate::{defs, mount, utils};
    use anyhow::{Context, Result, bail};
    use log::{info, warn};
    use std::io::Write;
    use std::path::Path;
    use std::time::{Duration, SystemTime, UNIX_EPOCH};

    fn now_epoch() -> u64 {
        SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .map_or(0, |d| d.as_secs())
    }

    fn load_config() -> ProtectorConfig {
        std::fs::read_to_string(defs::BOOT_PROTECTOR_CONF)
            .map_or_else(|_| ProtectorConfig::default(), |c| ProtectorConfig::parse(&c))
    }

    fn save_config(cfg: &ProtectorConfig) -> Result<()> {
        utils::ensure_dir_exists(defs::WORKING_DIR)?;
        std::fs::write(defs::BOOT_PROTECTOR_CONF, cfg.serialize())
            .context("write boot protector config")
    }

    fn load_state() -> ProtectorState {
        std::fs::read_to_string(defs::BOOT_PROTECTOR_STATE)
            .map_or_else(|_| ProtectorState::default(), |c| ProtectorState::parse(&c))
    }

    fn save_state(state: &ProtectorState) {
        if let Err(e) = utils::ensure_dir_exists(defs::WORKING_DIR)
            .and_then(|()| {
                std::fs::write(defs::BOOT_PROTECTOR_STATE, state.serialize())
                    .context("write boot protector state")
            })
        {
            warn!("boot protector: save state failed: {e:#}");
        }
    }

    fn append_log(line: &str) {
        let _ = utils::ensure_dir_exists(defs::WORKING_DIR);
        if let Ok(mut f) = std::fs::OpenOptions::new()
            .create(true)
            .append(true)
            .open(defs::BOOT_PROTECTOR_LOG)
        {
            let _ = writeln!(f, "{} {line}", now_epoch());
        }
        info!("boot protector: {line}");
    }

    pub fn record_history(id: &str, event: &str) {
        let _ = utils::ensure_dir_exists(defs::WORKING_DIR);
        if let Ok(mut f) = std::fs::OpenOptions::new()
            .create(true)
            .append(true)
            .open(defs::MODULE_HISTORY_LOG)
        {
            let _ = writeln!(f, "{} {id} {event}", now_epoch());
        }
    }

    fn load_history() -> Vec<HistoryEvent> {
        std::fs::read_to_string(defs::MODULE_HISTORY_LOG)
            .map_or_else(|_| Vec::new(), |c| parse_history(&c))
    }

    fn snapshot_modules() -> Vec<ModuleSnapshot> {
        let mut out = Vec::new();
        let Ok(entries) = std::fs::read_dir(defs::MODULE_DIR) else {
            return out;
        };
        for entry in entries.flatten() {
            let path = entry.path();
            if !path.is_dir() || !path.join("module.prop").exists() {
                continue;
            }
            let Some(id) = path.file_name().and_then(|n| n.to_str()) else {
                continue;
            };
            let enabled = !path.join(defs::DISABLE_FILE_NAME).exists()
                && !path.join(defs::REMOVE_FILE_NAME).exists();
            let prop_mtime = std::fs::metadata(path.join("module.prop"))
                .and_then(|m| m.modified())
                .ok()
                .and_then(|t| t.duration_since(UNIX_EPOCH).ok())
                .map_or(0, |d| d.as_secs());
            out.push(ModuleSnapshot {
                id: id.to_string(),
                enabled,
                prop_mtime,
            });
        }
        out.sort_by(|a, b| a.id.cmp(&b.id));
        out
    }

    fn disable_ids(ids: &[String], event: &str) -> Vec<String> {
        let mut done = Vec::new();
        for id in ids {
            let flag = Path::new(defs::MODULE_DIR)
                .join(id)
                .join(defs::DISABLE_FILE_NAME);
            match utils::ensure_file_exists(&flag) {
                Ok(()) => {
                    record_history(id, event);
                    done.push(id.clone());
                }
                Err(e) => warn!("boot protector: disable {id} failed: {e:#}"),
            }
        }
        done
    }

    struct Incident {
        epoch: u64,
        action: ProtectorAction,
        failed: u32,
        disabled: Vec<String>,
        fell_back: bool,
        mount_from: String,
        mount_to: String,
        reason: &'static str,
        suspect: String,
    }

    fn write_incident(incident: &Incident) {
        let content = format!(
            "epoch={}\naction={}\nfailed={}\ndisabled={}\nfell_back={}\n\
             mount_from={}\nmount_to={}\nreason={}\nsuspect={}\n",
            incident.epoch,
            incident.action.as_str(),
            incident.failed,
            incident.disabled.join(","),
            u8::from(incident.fell_back),
            incident.mount_from,
            incident.mount_to,
            incident.reason,
            incident.suspect,
        );
        if let Err(e) = std::fs::write(defs::BOOT_PROTECTOR_INCIDENT, content) {
            warn!("boot protector: write incident failed: {e}");
        }
        // AmbaSU30: append to the incident history for the conclusion
        // flow, culprit statistics, and settings history list.
        if let Ok(mut f) = std::fs::OpenOptions::new()
            .create(true)
            .append(true)
            .open(defs::BOOT_PROTECTOR_INCIDENTS)
        {
            let record = IncidentRecord {
                epoch: incident.epoch,
                action: incident.action.as_str().to_string(),
                failed: incident.failed,
                disabled: incident.disabled.clone(),
                fell_back: incident.fell_back,
                mount_from: incident.mount_from.clone(),
                mount_to: incident.mount_to.clone(),
                reason: incident.reason.to_string(),
                suspect: incident.suspect.clone(),
            };
            let _ = write!(f, "{}", serialize_incident_line(&record));
        }
        append_log(&format!(
            "RESCUE action={} failed={} disabled=[{}] fell_back={} mount {}->{} reason={}",
            incident.action.as_str(),
            incident.failed,
            incident.disabled.join(","),
            incident.fell_back,
            incident.mount_from,
            incident.mount_to,
            incident.reason,
        ));
        if !incident.suspect.is_empty() {
            append_log(&format!("suspected culprit: {}", incident.suspect));
        }
    }

    /// Execute the configured rescue action now. Returns disabled ids.
    fn run_rescue(
        cfg: &ProtectorConfig,
        state: &ProtectorState,
        reason: &'static str,
    ) -> Vec<String> {
        let modules = snapshot_modules();
        let history = load_history();
        let (to_disable, fell_back) =
            select_to_disable(cfg, &modules, &history, state.last_good);
        let disabled = disable_ids(&to_disable, "protector-disable");

        // Mount handling: the 2026-12-20 splash loop rode on OverlayFS, so
        // a rescue never leaves OverlayFS armed. Mount action goes further
        // and disables mounting entirely (explicit metamodule mode with no
        // metamodule is the verified no-mount path; never delete the file).
        let mount_from = mount::effective_mode().as_str().to_string();
        let mut mount_to = mount_from.clone();
        match cfg.action {
            ProtectorAction::Mount => {
                if mount::set_mode(mount::MountMode::Metamodule).is_ok() {
                    mount_to = "metamodule".to_string();
                }
            }
            _ if mount_from == "overlayfs" => {
                if mount::set_mode(mount::MountMode::Magic).is_ok() {
                    mount_to = "magic".to_string();
                }
            }
            _ => {}
        }

        let epoch = now_epoch();
        // AmbaSU31: freeze failed-boot evidence and diagnose from the log.
        // A strong evidence suspect beats the recency guess.
        let diag = bundle_and_diagnose(&disabled, epoch);
        let suspect = match diag.suspects.first() {
            Some(top) if top.score >= 40 => top.id.clone(),
            _ => suspect_module(&disabled, &modules, &history, epoch).unwrap_or_default(),
        };
        write_incident(&Incident {
            epoch,
            action: cfg.action,
            failed: state.failed,
            disabled: disabled.clone(),
            fell_back,
            mount_from,
            mount_to,
            reason,
            suspect,
        });
        disabled
    }

    fn process_trials() {
        let Ok(content) = std::fs::read_to_string(defs::TRIAL_MODULES_FILE) else {
            return;
        };
        let trials = parse_trials(&content);
        if trials.is_empty() {
            return;
        }
        let (remaining, disable) = advance_trials(&trials);
        if !disable.is_empty() {
            let done = disable_ids(&disable, "trial-expired");
            append_log(&format!(
                "trial modules expired after one boot, disabled=[{}]",
                done.join(",")
            ));
        }
        let _ = std::fs::write(defs::TRIAL_MODULES_FILE, serialize_trials(&remaining));
    }


    // ---- AmbaSU30: guided re-enable, snapshot, boot times ----

    fn load_guided() -> GuidedState {
        std::fs::read_to_string(defs::GUIDED_REENABLE_FILE)
            .map_or_else(|_| GuidedState::default(), |c| GuidedState::parse(&c))
    }

    fn save_guided(guided: &GuidedState) {
        let _ = utils::ensure_dir_exists(defs::WORKING_DIR);
        if let Err(e) = std::fs::write(defs::GUIDED_REENABLE_FILE, guided.serialize()) {
            warn!("boot protector: save guided state failed: {e}");
        }
    }

    fn load_trials() -> Vec<(String, TrialState)> {
        std::fs::read_to_string(defs::TRIAL_MODULES_FILE)
            .map_or_else(|_| Vec::new(), |c| parse_trials(&c))
    }

    fn save_trials(trials: &[(String, TrialState)]) {
        let _ = utils::ensure_dir_exists(defs::WORKING_DIR);
        let _ = std::fs::write(defs::TRIAL_MODULES_FILE, serialize_trials(trials));
    }

    fn arm_trial(id: &str) {
        let mut trials = load_trials();
        trials.retain(|(tid, _)| tid != id);
        trials.push((id.to_string(), TrialState::Armed));
        save_trials(&trials);
    }

    fn disarm_trial(id: &str) {
        let mut trials = load_trials();
        trials.retain(|(tid, _)| tid != id);
        save_trials(&trials);
    }

    fn enable_ids(ids: &[String], event: &str) -> Vec<String> {
        let mut done = Vec::new();
        for id in ids {
            let flag = Path::new(defs::MODULE_DIR)
                .join(id)
                .join(defs::DISABLE_FILE_NAME);
            match std::fs::remove_file(&flag) {
                Ok(()) => {
                    record_history(id, event);
                    done.push(id.clone());
                }
                Err(e) if e.kind() == std::io::ErrorKind::NotFound => {
                    done.push(id.clone());
                }
                Err(e) => warn!("boot protector: enable {id} failed: {e}"),
            }
        }
        done
    }

    fn load_snapshot() -> ModuleSnapshotFile {
        std::fs::read_to_string(defs::MODULE_SNAPSHOT_FILE)
            .map_or_else(|_| ModuleSnapshotFile::default(), |c| {
                ModuleSnapshotFile::parse(&c)
            })
    }

    /// Restore point: current module enable states + mount mode.
    pub fn snapshot_now(reason: &str) {
        let snapshot = ModuleSnapshotFile {
            epoch: now_epoch(),
            mount: mount::effective_mode().as_str().to_string(),
            modules: snapshot_modules()
                .iter()
                .map(|m| (m.id.clone(), m.enabled))
                .collect(),
        };
        let _ = utils::ensure_dir_exists(defs::WORKING_DIR);
        match std::fs::write(defs::MODULE_SNAPSHOT_FILE, snapshot.serialize()) {
            Ok(()) => append_log(&format!(
                "module snapshot saved ({reason}, {} modules, mount={})",
                snapshot.modules.len(),
                snapshot.mount
            )),
            Err(e) => warn!("boot protector: snapshot failed: {e}"),
        }
    }

    fn record_boot_time(state: &ProtectorState) {
        if state.pending_since == 0 {
            return;
        }
        let now = now_epoch();
        let duration = now.saturating_sub(state.pending_since);
        if duration == 0 || duration > 3600 {
            return;
        }
        let mut times = std::fs::read_to_string(defs::BOOT_TIMES_FILE)
            .map_or_else(|_| Vec::new(), |c| parse_boot_times(&c));
        times.push((now, duration));
        let times = trim_boot_times(&times, 30);
        let content: String = times
            .iter()
            .map(|(epoch, dur)| format!("{epoch} {dur}\n"))
            .collect();
        let _ = std::fs::write(defs::BOOT_TIMES_FILE, content);
    }

    /// A guided trial module was running and the boot never completed:
    /// it is the culprit. Runs at post-fs-data before scripts, so the
    /// culprit never executes again on the rescue boot.
    fn guided_culprit_check() -> bool {
        let mut guided = load_guided();
        if guided.current.is_empty() {
            return false;
        }
        if let Some(culprit) = guided.verdict_culprit() {
            disable_ids(std::slice::from_ref(&culprit), "guided-culprit");
            disarm_trial(&culprit);
            save_guided(&guided);
            append_log(&format!(
                "guided re-enable: {culprit} broke the boot, verdict culprit, \
                 {} left in queue",
                guided.queue.len()
            ));
            return true;
        }
        false
    }

    /// A guided trial module survived a full boot: verdict ok, it stays
    /// enabled (trial disarmed before it can auto-disable).
    fn guided_ok_check() -> bool {
        let mut guided = load_guided();
        if guided.current.is_empty() {
            return false;
        }
        if let Some(ok) = guided.verdict_ok() {
            disarm_trial(&ok);
            record_history(&ok, "guided-ok");
            save_guided(&guided);
            append_log(&format!(
                "guided re-enable: {ok} booted fine, verdict ok, {} left in queue",
                guided.queue.len()
            ));
            return guided.queue.is_empty();
        }
        false
    }

    /// post-fs-data hook: runs before common/module scripts and mounting.
    /// Fail-open by construction; callers ignore the result.
    pub fn on_post_fs_data() {
        let cfg = load_config();
        process_trials();
        if !cfg.enabled {
            append_log("disabled in config, skipping boot marker");
            rotate_evidence();
            return;
        }
        if utils::is_safe_mode() {
            // Kernel safe mode already disables everything; do not count
            // this boot against the protector.
            let mut state = load_state();
            state.pending = false;
            save_state(&state);
            append_log("safe mode boot, marker cleared without counting");
            rotate_evidence();
            return;
        }

        let mut state = load_state();
        if state.pending {
            // AmbaSU31: a targeted plan was pending and the boot still
            // failed: the targeted disable was not (only) the culprit.
            let mut targeted = load_targeted();
            if targeted.status == "pending" {
                targeted.status = "failed".to_string();
                save_targeted(&targeted);
                append_log(&format!(
                    "targeted plan failed: boot looped again with [{}] disabled",
                    targeted.targets.join(",")
                ));
            }
            // AmbaSU30: a guided trial was running on the failed boot.
            if guided_culprit_check() {
                state.rescue_pending = true;
            }
            state.failed = state.failed.saturating_add(1);
            append_log(&format!(
                "previous boot never completed (failed={}/{})",
                state.failed, cfg.threshold
            ));
        }
        state.pending = false;

        if state.failed >= cfg.threshold {
            run_rescue(&cfg, &state, "failed-boots");
            state.failed = 0;
            state.rescue_pending = true;
        }

        state.pending = true;
        state.pending_since = now_epoch();
        save_state(&state);
        // AmbaSU31: failed boot evidence is now prev (or bundled into the
        // incident); start a fresh evidence log for this boot's scripts.
        rotate_evidence();
        append_log(&format!(
            "boot marker written (threshold={} action={} timeout={}s)",
            cfg.threshold,
            cfg.action.as_str(),
            cfg.timeout_secs
        ));
        spawn_watchdog(cfg.timeout_secs);
    }

    /// boot-completed hook: this boot is good.
    pub fn on_boot_completed() {
        // AmbaSU31: targeted plan pending + clean boot = verdict confirmed.
        let mut targeted = load_targeted();
        if targeted.status == "pending" {
            targeted.status = "confirmed".to_string();
            save_targeted(&targeted);
            for id in &targeted.targets {
                record_history(id, "targeted-confirmed");
            }
            append_log(&format!(
                "targeted plan confirmed: booted fine with [{}] disabled",
                targeted.targets.join(",")
            ));
        }
        append_evidence("stage", "", "boot-completed", "boot completed");
        // AmbaSU30: guided trial survived the boot. Finishing the queue
        // re-raises the conclusion for the summary page; mid-queue the
        // guided state alone resumes the flow.
        let guided_finished = guided_ok_check();
        let mut state = load_state();
        if guided_finished {
            state.rescue_pending = true;
        }
        record_boot_time(&state);
        if state.pending || state.failed > 0 {
            append_log(&format!(
                "boot completed, clearing marker (failed was {})",
                state.failed
            ));
        }
        state.pending = false;
        state.failed = 0;
        state.last_good = now_epoch();
        save_state(&state);
        // Last-known-good restore point, only from a clean boot that is
        // not mid-rescue/guidance (that set is not proven good yet).
        if !state.rescue_pending && !load_guided().is_active() {
            snapshot_now("last-known-good");
        }
    }

    /// Detached watchdog for a boot that hangs without rebooting itself.
    fn spawn_watchdog(timeout_secs: u64) {
        // SAFETY: fork in a mostly single-threaded boot daemon; the child
        // only sleeps, reads props/files, and reboots. Parent returns at once.
        let pid = unsafe { libc::fork() };
        if pid != 0 {
            if pid < 0 {
                warn!("boot protector: watchdog fork failed, marker-only mode");
            }
            return;
        }
        // Child.
        unsafe {
            libc::setsid();
        }
        utils::switch_cgroups();
        let deadline = std::time::Instant::now() + Duration::from_secs(timeout_secs);
        loop {
            if utils::getprop("sys.boot_completed").as_deref() == Some("1") {
                std::process::exit(0);
            }
            if !load_state().pending {
                std::process::exit(0);
            }
            if std::time::Instant::now() >= deadline {
                break;
            }
            std::thread::sleep(Duration::from_secs(5));
        }
        // Timed out with the marker still pending: hung boot.
        let cfg = load_config();
        let mut state = load_state();
        if !cfg.enabled || !state.pending {
            std::process::exit(0);
        }
        state.failed = state.failed.saturating_add(1);
        let hung_stage = watchdog_stage_snapshot();
        append_evidence(
            "watchdog",
            "",
            &hung_stage,
            &format!("stuck {timeout_secs}s zygote={} bootanim={}",
                utils::getprop("init.svc.zygote").unwrap_or_default(),
                utils::getprop("init.svc.bootanim").unwrap_or_default()),
        );
        append_log(&format!(
            "watchdog: no boot_completed within {timeout_secs}s stage={hung_stage} (failed={}/{})",
            state.failed, cfg.threshold
        ));
        if state.failed >= cfg.threshold {
            run_rescue(&cfg, &state, "watchdog-timeout");
            state.failed = 0;
            state.rescue_pending = true;
        }
        state.pending = false;
        save_state(&state);
        append_log("watchdog: rebooting hung boot");
        // SAFETY: NUL-terminated C strings.
        unsafe {
            libc::__system_property_set(c"sys.powerctl".as_ptr(), c"reboot".as_ptr());
        }
        std::process::exit(0);
    }

    // ---- AmbaSU31: evidence capture + dynamic diagnosis ----

    fn append_evidence(kind: &str, module: &str, stage: &str, detail: &str) {
        let _ = utils::ensure_dir_exists(defs::WORKING_DIR);
        if let Ok(mut f) = std::fs::OpenOptions::new()
            .create(true)
            .append(true)
            .open(defs::BOOT_EVIDENCE_FILE)
        {
            let event = EvidenceEvent {
                epoch: now_epoch(),
                kind: kind.to_string(),
                module: module.to_string(),
                stage: stage.to_string(),
                detail: detail.to_string(),
            };
            let _ = write!(f, "{}", serialize_evidence(&event));
        }
    }

    /// Called from module.rs around every module boot script.
    pub fn trace_script_start(module: &str, stage: &str) {
        append_evidence("script-start", module, stage, "");
    }

    pub fn trace_script_end(module: &str, stage: &str, dur_secs: u64, status: i64) {
        append_evidence(
            "script-end",
            module,
            stage,
            &format!("dur={dur_secs} status={status}"),
        );
    }

    pub fn trace_script_timeout(module: &str, stage: &str, dur_secs: u64) {
        append_evidence(
            "script-timeout",
            module,
            stage,
            &format!("dur={dur_secs}"),
        );
        append_log(&format!(
            "evidence: {module} {stage}.sh still running after {dur_secs}s (hung)"
        ));
    }

    pub fn trace_mount_start(mode: &str) {
        append_evidence("mount-start", "", "mount", mode);
    }

    pub fn trace_mount_end(mode: &str, ok: bool, detail: &str) {
        append_evidence(
            if ok { "mount-end" } else { "mount-error" },
            "",
            "mount",
            &format!("mode={mode} {}", sanitize_detail(detail)),
        );
    }

    pub fn trace_mount_error(module: &str, detail: &str) {
        append_evidence("mount-error", module, "mount", detail);
    }

    /// Per-module script stderr capture file (append). Fail-open: None
    /// means the script keeps ksud's stderr like before.
    pub fn script_stderr_file(module: &str, stage: &str) -> Option<std::fs::File> {
        let _ = utils::ensure_dir_exists(defs::SCRIPT_STDERR_DIR);
        let path = Path::new(defs::SCRIPT_STDERR_DIR).join(format!("{module}.{stage}.log"));
        // Cap growth: truncate a stale oversized capture before appending.
        if std::fs::metadata(&path).is_ok_and(|m| m.len() > 256 * 1024) {
            let _ = std::fs::remove_file(&path);
        }
        std::fs::OpenOptions::new()
            .create(true)
            .append(true)
            .open(path)
            .ok()
    }

    fn read_tail(path: &str, max: usize) -> String {
        let Ok(content) = std::fs::read(path) else {
            return String::new();
        };
        let start = content.len().saturating_sub(max);
        String::from_utf8_lossy(&content[start..]).into_owned()
    }

    fn stderr_evidence(candidates: &[String]) -> Vec<(String, String, u32)> {
        let mut out = Vec::new();
        for id in candidates {
            let mut tail = String::new();
            let mut err_lines = 0u32;
            for stage in ["post-fs-data", "post-mount", "service"] {
                let path = format!("{}{id}.{stage}.log", defs::SCRIPT_STDERR_DIR);
                let content = read_tail(&path, 32 * 1024);
                for line in content.lines() {
                    let lower = line.to_ascii_lowercase();
                    if lower.contains("error")
                        || lower.contains("failed")
                        || lower.contains("denied")
                        || lower.contains("not found")
                        || lower.contains("permission")
                    {
                        err_lines += 1;
                        tail = sanitize_detail(line);
                    }
                }
            }
            if err_lines > 0 {
                out.push((id.clone(), tail, err_lines));
            }
        }
        out
    }

    fn denial_evidence(candidates: &[String]) -> Vec<(String, u32, String)> {
        let mut merged: Vec<(String, u32, String)> = Vec::new();
        for name in ["logcat.old.log", "dmesg.old.log", "logcat.log", "dmesg.log"] {
            let content = read_tail(&format!("{}{name}", defs::LOG_DIR), 512 * 1024);
            for (id, count, sample) in count_denials(&content, candidates) {
                if let Some(entry) = merged.iter_mut().find(|(n, _, _)| n == &id) {
                    entry.1 += count;
                } else {
                    merged.push((id, count, sample));
                }
            }
        }
        merged
    }

    fn load_evidence_file(path: &str) -> Vec<EvidenceEvent> {
        std::fs::read_to_string(path)
            .map_or_else(|_| Vec::new(), |c| parse_evidence(&c))
    }

    /// Build the diagnosis for the last incident from its evidence
    /// bundle (falling back to prev/current boot evidence).
    fn build_diagnosis(candidates: &[String], incident_epoch: u64) -> Diagnosis {
        let mut evidence = load_evidence_file(defs::BOOT_INCIDENT_EVIDENCE);
        if evidence.is_empty() {
            evidence = load_evidence_file(defs::BOOT_EVIDENCE_PREV);
        }
        let modules = snapshot_modules();
        let history = load_history();
        let state = load_state();
        let denials = denial_evidence(candidates);
        let stderr = stderr_evidence(candidates);
        let guided = load_guided();
        let mut culprits: Vec<String> = guided
            .verdicts
            .iter()
            .filter(|(_, v)| v == "culprit")
            .map(|(id, _)| id.clone())
            .collect();
        // AmbaSU31: confirmed targeted plans count as culprit verdicts.
        let targeted = load_targeted();
        if targeted.status == "confirmed" {
            culprits.extend(targeted.targets.iter().cloned());
        }
        diagnose(&DiagnosisInput {
            evidence: &evidence,
            candidates,
            modules: &modules,
            history: &history,
            last_good: state.last_good,
            incident_epoch,
            denials: &denials,
            stderr: &stderr,
            guided_culprits: &culprits,
        })
    }

    fn print_diagnosis(diag: &Diagnosis) {
        println!("diag_confidence={}", diag.confidence);
        println!("diag_hung_stage={}", diag.hung_stage);
        println!("diag_mount_error={}", diag.mount_error);
        for s in &diag.suspects {
            println!("diag_suspect={}:{}", s.id, s.score);
            for reason in &s.reasons {
                println!("diag_reason={}:{}", s.id, reason);
            }
            if !s.quote.is_empty() {
                println!("diag_quote={}:{}", s.id, s.quote);
            }
        }
    }

    fn save_diagnosis(diag: &Diagnosis) {
        let mut out = format!(
            "confidence={}\nhung_stage={}\nmount_error={}\n",
            diag.confidence, diag.hung_stage, diag.mount_error
        );
        for s in &diag.suspects {
            out.push_str(&format!("suspect={}:{}\n", s.id, s.score));
            for reason in &s.reasons {
                out.push_str(&format!("reason={}:{}\n", s.id, reason));
            }
            if !s.quote.is_empty() {
                out.push_str(&format!("quote={}:{}\n", s.id, s.quote));
            }
        }
        let _ = std::fs::write(defs::BOOT_DIAGNOSIS_FILE, out);
    }

    /// Freeze the failed boot's evidence as the incident bundle and
    /// diagnose it. Called by run_rescue after disabling.
    fn bundle_and_diagnose(disabled: &[String], incident_epoch: u64) -> Diagnosis {
        let _ = std::fs::copy(defs::BOOT_EVIDENCE_FILE, defs::BOOT_INCIDENT_EVIDENCE);
        let diag = build_diagnosis(disabled, incident_epoch);
        save_diagnosis(&diag);
        if let Some(top) = diag.suspects.first() {
            append_log(&format!(
                "diagnosis: confidence={} top suspect {} score={} reasons=[{}]",
                diag.confidence,
                top.id,
                top.score,
                top.reasons.join(",")
            ));
        } else {
            append_log("diagnosis: no clear culprit in log evidence");
        }
        diag
    }

    fn load_targeted() -> TargetedPlan {
        std::fs::read_to_string(defs::TARGETED_PLAN_FILE)
            .map_or_else(|_| TargetedPlan::default(), |c| TargetedPlan::parse(&c))
    }

    fn save_targeted(plan: &TargetedPlan) {
        let _ = utils::ensure_dir_exists(defs::WORKING_DIR);
        let _ = std::fs::write(defs::TARGETED_PLAN_FILE, plan.serialize());
    }

    fn print_targeted(plan: &TargetedPlan) {
        println!("targeted_epoch={}", plan.epoch);
        println!("targeted_targets={}", plan.targets.join(","));
        println!("targeted_status={}", plan.status);
    }

    /// Rotate per-boot evidence: the just-finished boot becomes prev.
    fn rotate_evidence() {
        let _ = std::fs::rename(defs::BOOT_EVIDENCE_FILE, defs::BOOT_EVIDENCE_PREV);
        append_evidence("boot", "", "post-fs-data", "boot started");
    }

    /// Watchdog snapshot: which stage the hung boot died in, from props
    /// plus the last evidence event.
    fn watchdog_stage_snapshot() -> String {
        let evidence = load_evidence_file(defs::BOOT_EVIDENCE_FILE);
        if let Some(last) = evidence.iter().rev().find(|e| e.kind == "script-start") {
            let ended = evidence.iter().any(|e| {
                e.module == last.module
                    && e.stage == last.stage
                    && (e.kind == "script-end" || e.kind == "script-timeout")
                    && e.epoch >= last.epoch
            });
            if !ended {
                return last.stage.clone();
            }
        }
        if utils::getprop("init.svc.zygote").as_deref() != Some("running") {
            return "zygote".to_string();
        }
        if utils::getprop("init.svc.bootanim").as_deref() == Some("running") {
            return "bootanim".to_string();
        }
        "late-boot".to_string()
    }


    // ---- CLI (manager talks to these; output is key=value lines) ----

    pub fn cli_status() -> Result<()> {
        let cfg = load_config();
        let state = load_state();
        println!("enabled={}", u8::from(cfg.enabled));
        println!("threshold={}", cfg.threshold);
        println!("action={}", cfg.action.as_str());
        println!("timeout={}", cfg.timeout_secs);
        println!("whitelist={}", cfg.whitelist.join(","));
        println!("protect_lsposed={}", u8::from(cfg.protect_lsposed));
        println!("protect_zygisk={}", u8::from(cfg.protect_zygisk));
        println!("failed={}", state.failed);
        println!("pending={}", u8::from(state.pending));
        println!("pending_since={}", state.pending_since);
        println!("last_good={}", state.last_good);
        println!("rescue_pending={}", u8::from(state.rescue_pending));
        if let Ok(incident) = std::fs::read_to_string(defs::BOOT_PROTECTOR_INCIDENT) {
            for line in incident.lines() {
                if let Some((k, v)) = line.split_once('=') {
                    println!("incident_{}={}", k.trim(), v.trim());
                }
            }
        }
        if let Ok(trials) = std::fs::read_to_string(defs::TRIAL_MODULES_FILE) {
            for (id, state) in parse_trials(&trials) {
                println!(
                    "trial={id}:{}",
                    match state {
                        TrialState::Armed => "armed",
                        TrialState::Active => "active",
                    }
                );
            }
        }
        let history = load_history();
        for ev in history.iter().rev().take(50).rev() {
            println!("hist={} {} {}", ev.epoch, ev.id, ev.event);
        }
        // AmbaSU30 conclusion flow state.
        let guided = load_guided();
        println!("guided_incident={}", guided.incident_epoch);
        print_guided(&guided);
        let snapshot = load_snapshot();
        println!("snapshot_epoch={}", snapshot.epoch);
        println!("snapshot_mount={}", snapshot.mount);
        println!("snapshot_modules={}", snapshot.modules.len());
        let incidents = std::fs::read_to_string(defs::BOOT_PROTECTOR_INCIDENTS)
            .map_or_else(|_| Vec::new(), |c| parse_incidents(&c));
        for incident in incidents.iter().rev().take(20).rev() {
            print!("incident_hist={}", serialize_incident_line(incident));
        }
        let culprits: Vec<String> = guided
            .verdicts
            .iter()
            .filter(|(_, v)| v == "culprit")
            .map(|(id, _)| id.clone())
            .collect();
        for (id, count) in culprit_stats(&incidents, &culprits) {
            println!("culprit_stat={id}:{count}");
        }
        let boot_times = std::fs::read_to_string(defs::BOOT_TIMES_FILE)
            .map_or_else(|_| Vec::new(), |c| parse_boot_times(&c));
        for (epoch, duration) in boot_times.iter().rev().take(30).rev() {
            println!("boottime={epoch}:{duration}");
        }
        // AmbaSU31: log-driven diagnosis for the last incident.
        let incident_disabled: Vec<String> =
            std::fs::read_to_string(defs::BOOT_PROTECTOR_INCIDENT)
                .map_or_else(|_| Vec::new(), |content| {
                    super::parse_kv(&content)
                        .iter()
                        .find(|(k, _)| k == "disabled")
                        .map(|(_, v)| {
                            v.split(',')
                                .map(|x| x.trim().to_string())
                                .filter(|x| !x.is_empty())
                                .collect()
                        })
                        .unwrap_or_default()
                });
        let diag = build_diagnosis(&incident_disabled, incident_epoch());
        print_diagnosis(&diag);
        print_targeted(&load_targeted());
        Ok(())
    }

    pub fn cli_set(pairs: &[String]) -> Result<()> {
        let mut cfg = load_config();
        for pair in pairs {
            let Some((key, value)) = pair.split_once('=') else {
                bail!("expected key=value, got {pair}");
            };
            match key.trim() {
                "enabled" => {
                    cfg.enabled = super::parse_bool(value)
                        .ok_or_else(|| anyhow::anyhow!("bad enabled value: {value}"))?;
                }
                "threshold" => {
                    cfg.threshold = value
                        .parse::<u32>()
                        .map_err(|_| anyhow::anyhow!("bad threshold: {value}"))?
                        .clamp(1, 5);
                }
                "action" => {
                    cfg.action = ProtectorAction::parse(value)
                        .ok_or_else(|| anyhow::anyhow!("bad action: {value}"))?;
                }
                "timeout" => {
                    cfg.timeout_secs = value
                        .parse::<u64>()
                        .map_err(|_| anyhow::anyhow!("bad timeout: {value}"))?
                        .clamp(30, 900);
                }
                "whitelist" => {
                    cfg.whitelist = value
                        .split(',')
                        .map(|s| s.trim().to_string())
                        .filter(|s| !s.is_empty())
                        .collect();
                }
                "protect_lsposed" => {
                    cfg.protect_lsposed = super::parse_bool(value)
                        .ok_or_else(|| anyhow::anyhow!("bad protect_lsposed: {value}"))?;
                }
                "protect_zygisk" => {
                    cfg.protect_zygisk = super::parse_bool(value)
                        .ok_or_else(|| anyhow::anyhow!("bad protect_zygisk: {value}"))?;
                }
                other => bail!("unknown boot-protector key: {other}"),
            }
        }
        save_config(&cfg)?;
        append_log(&format!(
            "config updated: enabled={} threshold={} action={} timeout={}",
            cfg.enabled,
            cfg.threshold,
            cfg.action.as_str(),
            cfg.timeout_secs
        ));
        println!("ok");
        Ok(())
    }

    /// Dry run: what happens if this boot (or the next) fails. No writes.
    pub fn cli_simulate() -> Result<()> {
        let cfg = load_config();
        let state = load_state();
        let modules = snapshot_modules();
        let history = load_history();
        let (to_disable, fell_back) =
            select_to_disable(&cfg, &modules, &history, state.last_good);
        let mount_from = mount::effective_mode().as_str();
        let mount_to = match cfg.action {
            ProtectorAction::Mount => "metamodule",
            _ if mount_from == "overlayfs" => "magic",
            _ => mount_from,
        };
        println!("enabled={}", u8::from(cfg.enabled));
        println!("failed_now={}", state.failed);
        println!("threshold={}", cfg.threshold);
        println!(
            "would_trigger_next_failure={}",
            u8::from(cfg.enabled && state.failed + 1 >= cfg.threshold)
        );
        println!("action={}", cfg.action.as_str());
        println!("disable={}", to_disable.join(","));
        println!("fell_back={}", u8::from(fell_back));
        println!("mount_from={mount_from}");
        println!("mount_to={mount_to}");
        Ok(())
    }

    pub fn cli_clear_log() -> Result<()> {
        let _ = std::fs::remove_file(defs::BOOT_PROTECTOR_LOG);
        let _ = std::fs::remove_file(defs::BOOT_PROTECTOR_INCIDENT);
        let mut state = load_state();
        state.rescue_pending = false;
        save_state(&state);
        println!("ok");
        Ok(())
    }

    pub fn cli_ack_rescue() -> Result<()> {
        let mut state = load_state();
        state.rescue_pending = false;
        save_state(&state);
        println!("ok");
        Ok(())
    }

    pub fn cli_trial(id: &str) -> Result<()> {
        crate::module::validate_module_id(id)?;
        let module_path = Path::new(defs::MODULE_DIR).join(id);
        if !module_path.exists() {
            bail!("Module {id} not found");
        }
        // Enable it (takes effect next boot) and arm the one-boot trial.
        let _ = std::fs::remove_file(module_path.join(defs::DISABLE_FILE_NAME));
        let mut trials = std::fs::read_to_string(defs::TRIAL_MODULES_FILE)
            .map_or_else(|_| Vec::new(), |c| parse_trials(&c));
        trials.retain(|(tid, _)| tid != id);
        trials.push((id.to_string(), TrialState::Armed));
        utils::ensure_dir_exists(defs::WORKING_DIR)?;
        std::fs::write(defs::TRIAL_MODULES_FILE, serialize_trials(&trials))?;
        record_history(id, "trial");
        append_log(&format!("trial armed for {id} (one boot only)"));
        println!("ok");
        Ok(())
    }

    pub fn cli_untrial(id: &str) -> Result<()> {
        let mut trials = std::fs::read_to_string(defs::TRIAL_MODULES_FILE)
            .map_or_else(|_| Vec::new(), |c| parse_trials(&c));
        trials.retain(|(tid, _)| tid != id);
        let _ = std::fs::write(defs::TRIAL_MODULES_FILE, serialize_trials(&trials));
        println!("ok");
        Ok(())
    }

    /// Disable recently changed (risky) modules; manager reboots after.
    pub fn cli_safe_reboot() -> Result<()> {
        let cfg = load_config();
        let state = load_state();
        let modules = snapshot_modules();
        let history = load_history();
        let mut new_cfg = cfg.clone();
        new_cfg.action = ProtectorAction::NewOnly;
        let (to_disable, fell_back) =
            select_to_disable(&new_cfg, &modules, &history, state.last_good);
        // Safe reboot only disables identifiable risky modules; when none
        // are identifiable it disables nothing (plain reboot) instead of
        // the rescue fallback-to-all.
        let disabled = if fell_back {
            Vec::new()
        } else {
            disable_ids(&to_disable, "safe-reboot-disable")
        };
        append_log(&format!(
            "safe reboot prepared, disabled=[{}]",
            disabled.join(",")
        ));
        println!("disabled={}", disabled.join(","));
        Ok(())
    }
    // ---- AmbaSU30 conclusion flow CLI ----

    fn incident_epoch() -> u64 {
        std::fs::read_to_string(defs::BOOT_PROTECTOR_INCIDENT)
            .ok()
            .and_then(|content| {
                super::parse_kv(&content)
                    .iter()
                    .find(|(k, _)| k == "epoch")
                    .and_then(|(_, v)| v.parse().ok())
            })
            .unwrap_or(0)
    }

    fn print_guided(guided: &GuidedState) {
        println!("guided_plan={}", guided.plan);
        println!("guided_queue={}", guided.queue.join(","));
        println!("guided_current={}", guided.current);
        println!(
            "guided_verdicts={}",
            guided
                .verdicts
                .iter()
                .map(|(id, v)| format!("{id}:{v}"))
                .collect::<Vec<_>>()
                .join(",")
        );
    }

    /// Start guided one-by-one re-enable over the given module ids.
    pub fn cli_guide_start(ids_csv: &str) -> Result<()> {
        let installed: Vec<String> = snapshot_modules().iter().map(|m| m.id.clone()).collect();
        let queue: Vec<String> = ids_csv
            .split(',')
            .map(|s| s.trim().to_string())
            .filter(|id| installed.contains(id))
            .collect();
        if queue.is_empty() {
            bail!("no installed modules in guide queue");
        }
        // Suspect goes last: prove the innocent ones first.
        let guided = GuidedState::start(incident_epoch(), queue);
        save_guided(&guided);
        append_log(&format!(
            "guided re-enable started, queue=[{}]",
            guided.queue.join(",")
        ));
        print_guided(&guided);
        println!("ok");
        Ok(())
    }

    /// Enable the next queued module as a one-boot trial.
    pub fn cli_guide_next() -> Result<()> {
        let mut guided = load_guided();
        match guided.next_candidate() {
            Some(id) => {
                enable_ids(std::slice::from_ref(&id), "guided-trial");
                arm_trial(&id);
                save_guided(&guided);
                append_log(&format!(
                    "guided re-enable: trialing {id} for one boot, {} left after it",
                    guided.queue.len()
                ));
                let mut state = load_state();
                state.rescue_pending = false;
                save_state(&state);
                println!("next={id}");
            }
            None => println!("next="),
        }
        print_guided(&guided);
        println!("ok");
        Ok(())
    }

    /// Stop guidance; a trialing module is disabled again (safe side).
    pub fn cli_guide_stop() -> Result<()> {
        let mut guided = load_guided();
        if !guided.current.is_empty() {
            let current = guided.current.clone();
            disable_ids(std::slice::from_ref(&current), "guided-stop");
            disarm_trial(&current);
            guided.current.clear();
        }
        guided.plan = "stopped".to_string();
        guided.queue.clear();
        save_guided(&guided);
        append_log("guided re-enable stopped by user");
        print_guided(&guided);
        println!("ok");
        Ok(())
    }

    /// Conclusion plan: keep everything the rescue disabled, disabled.
    pub fn cli_guide_keep() -> Result<()> {
        let mut guided = load_guided();
        if !guided.current.is_empty() {
            let current = guided.current.clone();
            disable_ids(std::slice::from_ref(&current), "guided-keep");
            disarm_trial(&current);
            guided.current.clear();
        }
        guided.plan = "keep".to_string();
        guided.queue.clear();
        save_guided(&guided);
        let mut state = load_state();
        state.rescue_pending = false;
        save_state(&state);
        append_log("conclusion: keep rescued modules disabled");
        print_guided(&guided);
        println!("ok");
        Ok(())
    }

    /// Conclusion plan: re-enable the incident's disabled set except the
    /// suspect (empty suspect re-enables all of them).
    pub fn cli_guide_except(suspect: &str) -> Result<()> {
        let disabled: Vec<String> = std::fs::read_to_string(defs::BOOT_PROTECTOR_INCIDENT)
            .map_or_else(|_| Vec::new(), |content| {
                super::parse_kv(&content)
                    .iter()
                    .find(|(k, _)| k == "disabled")
                    .map(|(_, v)| {
                        v.split(',')
                            .map(|s| s.trim().to_string())
                            .filter(|s| !s.is_empty())
                            .collect()
                    })
                    .unwrap_or_default()
            });
        let to_enable: Vec<String> = disabled
            .into_iter()
            .filter(|id| id != suspect)
            .collect();
        let enabled = enable_ids(&to_enable, "guided-except");
        let mut guided = load_guided();
        guided.plan = "except".to_string();
        guided.queue.clear();
        guided.current.clear();
        save_guided(&guided);
        let mut state = load_state();
        state.rescue_pending = false;
        save_state(&state);
        append_log(&format!(
            "conclusion: re-enabled [{}], suspect {suspect} stays disabled",
            enabled.join(",")
        ));
        println!("enabled={}", enabled.join(","));
        print_guided(&guided);
        println!("ok");
        Ok(())
    }

    /// AmbaSU31: ranked log-evidence diagnosis for the last incident.
    pub fn cli_diagnose() -> Result<()> {
        let disabled: Vec<String> = std::fs::read_to_string(defs::BOOT_PROTECTOR_INCIDENT)
            .map_or_else(|_| Vec::new(), |content| {
                super::parse_kv(&content)
                    .iter()
                    .find(|(k, _)| k == "disabled")
                    .map(|(_, v)| {
                        v.split(',')
                            .map(|x| x.trim().to_string())
                            .filter(|x| !x.is_empty())
                            .collect()
                    })
                    .unwrap_or_default()
            });
        let candidates = if disabled.is_empty() {
            snapshot_modules()
                .iter()
                .filter(|m| m.enabled)
                .map(|m| m.id.clone())
                .collect()
        } else {
            disabled
        };
        let diag = build_diagnosis(&candidates, incident_epoch());
        save_diagnosis(&diag);
        print_diagnosis(&diag);
        println!("ok");
        Ok(())
    }

    /// AmbaSU31 targeted plan: keep the named modules disabled, bring
    /// back everything else the rescue disabled. Outcome (confirmed /
    /// failed) is recorded after the next boot.
    pub fn cli_targeted_disable(ids_csv: &str) -> Result<()> {
        let installed: Vec<String> = snapshot_modules().iter().map(|m| m.id.clone()).collect();
        let targets: Vec<String> = ids_csv
            .split(',')
            .map(|x| x.trim().to_string())
            .filter(|id| installed.contains(id))
            .collect();
        if targets.is_empty() {
            bail!("no installed modules in targeted list");
        }
        let incident_disabled: Vec<String> =
            std::fs::read_to_string(defs::BOOT_PROTECTOR_INCIDENT)
                .map_or_else(|_| Vec::new(), |content| {
                    super::parse_kv(&content)
                        .iter()
                        .find(|(k, _)| k == "disabled")
                        .map(|(_, v)| {
                            v.split(',')
                                .map(|x| x.trim().to_string())
                                .filter(|x| !x.is_empty())
                                .collect()
                        })
                        .unwrap_or_default()
                });
        let disabled = disable_ids(&targets, "targeted-disable");
        let reenable = targeted_reenable(&incident_disabled, &targets);
        let enabled = enable_ids(&reenable, "targeted-reenable");
        let plan = TargetedPlan {
            epoch: now_epoch(),
            incident_epoch: incident_epoch(),
            targets: targets.clone(),
            status: "pending".to_string(),
        };
        save_targeted(&plan);
        let mut guided = load_guided();
        guided.plan = "targeted".to_string();
        guided.queue.clear();
        guided.current.clear();
        save_guided(&guided);
        let mut state = load_state();
        state.rescue_pending = false;
        save_state(&state);
        append_log(&format!(
            "conclusion targeted: keep [{}] disabled, re-enabled [{}]",
            disabled.join(","),
            enabled.join(",")
        ));
        println!("disabled={}", disabled.join(","));
        println!("enabled={}", enabled.join(","));
        print_targeted(&plan);
        println!("ok");
        Ok(())
    }

    pub fn cli_snapshot() -> Result<()> {
        snapshot_now("manual");
        let snapshot = load_snapshot();
        println!("snapshot_epoch={}", snapshot.epoch);
        println!("snapshot_modules={}", snapshot.modules.len());
        println!("ok");
        Ok(())
    }

    /// One-tap last-known-good restore (reboot to apply).
    pub fn cli_restore_snapshot() -> Result<()> {
        let snapshot = load_snapshot();
        if snapshot.modules.is_empty() {
            bail!("no module snapshot saved yet");
        }
        let modules = snapshot_modules();
        let (enable, disable) = restore_plan(&snapshot, &modules);
        let enabled = enable_ids(&enable, "snapshot-restore");
        let disabled = disable_ids(&disable, "snapshot-restore");
        let mut mount_to = mount::effective_mode().as_str().to_string();
        if let Some(mode) = mount::MountMode::parse(&snapshot.mount) {
            if mount::set_mode(mode).is_ok() {
                mount_to = snapshot.mount.clone();
            }
        }
        append_log(&format!(
            "snapshot restored ({}): enabled=[{}] disabled=[{}] mount={mount_to}",
            snapshot.epoch,
            enabled.join(","),
            disabled.join(",")
        ));
        println!("enabled={}", enabled.join(","));
        println!("disabled={}", disabled.join(","));
        println!("mount={mount_to}");
        println!("ok");
        Ok(())
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn module(id: &str, enabled: bool, mtime: u64) -> ModuleSnapshot {
        ModuleSnapshot {
            id: id.to_string(),
            enabled,
            prop_mtime: mtime,
        }
    }

    #[test]
    fn config_defaults_and_roundtrip() {
        let cfg = ProtectorConfig::default();
        assert!(cfg.enabled);
        assert_eq!(cfg.threshold, 2);
        assert_eq!(cfg.action, ProtectorAction::All);
        assert_eq!(ProtectorConfig::parse(&cfg.serialize()), cfg);
        let parsed = ProtectorConfig::parse(
            "enabled=0\nthreshold=3\naction=new\ntimeout=60\nwhitelist=a,b\nprotect_lsposed=1\n",
        );
        assert!(!parsed.enabled);
        assert_eq!(parsed.threshold, 3);
        assert_eq!(parsed.action, ProtectorAction::NewOnly);
        assert_eq!(parsed.timeout_secs, 60);
        assert_eq!(parsed.whitelist, vec!["a", "b"]);
        assert!(parsed.protect_lsposed);
        // Out-of-range values clamp instead of breaking boot logic.
        let clamped = ProtectorConfig::parse("threshold=99\ntimeout=5\n");
        assert_eq!(clamped.threshold, 5);
        assert_eq!(clamped.timeout_secs, 30);
        // Garbage falls back to defaults.
        assert_eq!(ProtectorConfig::parse("nonsense\n=x\n"), ProtectorConfig::default());
    }

    #[test]
    fn state_roundtrip() {
        let state = ProtectorState {
            failed: 1,
            pending: true,
            pending_since: 123,
            last_good: 100,
            rescue_pending: true,
        };
        assert_eq!(ProtectorState::parse(&state.serialize()), state);
        assert_eq!(ProtectorState::parse(""), ProtectorState::default());
    }

    #[test]
    fn whitelist_and_protected_toggles() {
        let mut cfg = ProtectorConfig {
            whitelist: vec!["keepme".to_string()],
            protect_lsposed: true,
            protect_zygisk: true,
            ..ProtectorConfig::default()
        };
        assert!(cfg.is_protected("keepme"));
        assert!(cfg.is_protected("zygisk_lsposed"));
        assert!(cfg.is_protected("zygisksu"));
        assert!(cfg.is_protected("yetanotherbootloopprotector"));
        assert!(!cfg.is_protected("oneui_privapp_injector"));
        cfg.protect_lsposed = false;
        cfg.protect_zygisk = false;
        assert!(!cfg.is_protected("zygisk_lsposed"));
        // Bootloop protectors stay protected regardless of toggles.
        assert!(cfg.is_protected("some_bootloop_guard"));
    }

    #[test]
    fn select_all_skips_disabled_and_protected() {
        let cfg = ProtectorConfig {
            whitelist: vec!["keepme".to_string()],
            ..ProtectorConfig::default()
        };
        let modules = vec![
            module("a", true, 0),
            module("b", false, 0),
            module("keepme", true, 0),
        ];
        let (picked, fell_back) = select_to_disable(&cfg, &modules, &[], 100);
        assert_eq!(picked, vec!["a"]);
        assert!(!fell_back);
    }

    #[test]
    fn select_new_only_uses_history_and_mtime() {
        let cfg = ProtectorConfig {
            action: ProtectorAction::NewOnly,
            ..ProtectorConfig::default()
        };
        let modules = vec![
            module("old", true, 50),
            module("fresh_enable", true, 50),
            module("fresh_install", true, 150),
        ];
        let history = parse_history("120 fresh_enable enable\n90 old enable\n");
        let (picked, fell_back) = select_to_disable(&cfg, &modules, &history, 100);
        assert_eq!(picked, vec!["fresh_enable", "fresh_install"]);
        assert!(!fell_back);
    }

    #[test]
    fn select_new_only_falls_back_to_all_when_nothing_new() {
        let cfg = ProtectorConfig {
            action: ProtectorAction::NewOnly,
            ..ProtectorConfig::default()
        };
        let modules = vec![module("a", true, 50), module("b", true, 60)];
        let (picked, fell_back) = select_to_disable(&cfg, &modules, &[], 100);
        assert_eq!(picked, vec!["a", "b"]);
        assert!(fell_back);
        // No last_good yet: nothing is identifiable as new either.
        let (_, fell_back) = select_to_disable(&cfg, &modules, &[], 0);
        assert!(fell_back);
    }

    #[test]
    fn select_mount_disables_nothing() {
        let cfg = ProtectorConfig {
            action: ProtectorAction::Mount,
            ..ProtectorConfig::default()
        };
        let modules = vec![module("a", true, 0)];
        let (picked, fell_back) = select_to_disable(&cfg, &modules, &[], 100);
        assert!(picked.is_empty());
        assert!(!fell_back);
    }

    #[test]
    fn trial_advances_one_boot_then_expires() {
        let trials = parse_trials("mod_a armed\nmod_b active\n");
        let (remaining, disable) = advance_trials(&trials);
        assert_eq!(remaining, vec![("mod_a".to_string(), TrialState::Active)]);
        assert_eq!(disable, vec!["mod_b"]);
        let (remaining, disable) = advance_trials(&remaining);
        assert!(remaining.is_empty());
        assert_eq!(disable, vec!["mod_a"]);
        assert_eq!(
            parse_trials(&serialize_trials(&trials)),
            trials
        );
    }

#[test]
    fn guided_state_machine_full_walk() {
        let mut guided = GuidedState::start(
            1000,
            vec!["a".to_string(), "b".to_string(), "suspect".to_string()],
        );
        assert!(guided.is_active());
        // Next is idempotent while a trial is running.
        assert_eq!(guided.next_candidate().as_deref(), Some("a"));
        assert_eq!(guided.next_candidate().as_deref(), Some("a"));
        assert_eq!(guided.queue, vec!["b", "suspect"]);
        // Good boot verdicts ok and advances.
        assert_eq!(guided.verdict_ok().as_deref(), Some("a"));
        assert_eq!(guided.next_candidate().as_deref(), Some("b"));
        // Failed boot verdicts culprit; queue keeps the rest.
        assert_eq!(guided.verdict_culprit().as_deref(), Some("b"));
        assert_eq!(guided.queue, vec!["suspect"]);
        assert!(guided.is_active());
        assert_eq!(guided.next_candidate().as_deref(), Some("suspect"));
        assert_eq!(guided.verdict_ok().as_deref(), Some("suspect"));
        assert!(!guided.is_active());
        assert_eq!(guided.next_candidate(), None);
        // Verdict with nothing trialing is a no-op.
        assert_eq!(guided.verdict_culprit(), None);
        assert_eq!(
            guided.verdicts,
            vec![
                ("a".to_string(), "ok".to_string()),
                ("b".to_string(), "culprit".to_string()),
                ("suspect".to_string(), "ok".to_string()),
            ]
        );
    }

    #[test]
    fn guided_state_roundtrip_and_resume() {
        let mut guided = GuidedState::start(42, vec!["x".to_string(), "y".to_string()]);
        guided.next_candidate();
        guided.verdict_ok();
        guided.next_candidate();
        let parsed = GuidedState::parse(&guided.serialize());
        assert_eq!(parsed, guided);
        // Resume after reboot: current trial is still the candidate.
        let mut resumed = parsed;
        assert_eq!(resumed.next_candidate().as_deref(), Some("y"));
        assert_eq!(GuidedState::parse(""), GuidedState::default());
        assert!(!GuidedState::default().is_active());
    }

    #[test]
    fn suspect_is_most_recent_change() {
        let modules = vec![module("old", false, 500), module("fresh", false, 900)];
        let history = parse_history("100 old enable\n800 fresh enable\n950 fresh disable\n");
        let disabled = vec!["old".to_string(), "fresh".to_string()];
        assert_eq!(
            suspect_module(&disabled, &modules, &history, 1000).as_deref(),
            Some("fresh")
        );
        // Events after the incident do not count.
        assert_eq!(
            suspect_module(&disabled, &modules, &history, 700).as_deref(),
            Some("old")
        );
        // No history: freshest module.prop wins.
        assert_eq!(
            suspect_module(&disabled, &modules, &[], 1000).as_deref(),
            Some("fresh")
        );
        // Nothing known: no suspect rather than a guess.
        assert_eq!(
            suspect_module(&["ghost".to_string()], &modules, &[], 1000),
            None
        );
    }

    #[test]
    fn incident_history_roundtrip() {
        let record = IncidentRecord {
            epoch: 1234,
            action: "all".to_string(),
            failed: 2,
            disabled: vec!["a".to_string(), "b".to_string()],
            fell_back: true,
            mount_from: "overlayfs".to_string(),
            mount_to: "magic".to_string(),
            reason: "failed-boots".to_string(),
            suspect: "b".to_string(),
        };
        let empty = IncidentRecord {
            epoch: 99,
            action: "mount".to_string(),
            failed: 2,
            disabled: Vec::new(),
            fell_back: false,
            mount_from: "magic".to_string(),
            mount_to: "metamodule".to_string(),
            reason: "watchdog-timeout".to_string(),
            suspect: String::new(),
        };
        let content = serialize_incident_line(&record) + &serialize_incident_line(&empty);
        assert_eq!(parse_incidents(&content), vec![record, empty]);
        assert!(parse_incidents("garbage\n1 2 3\n").is_empty());
    }

    #[test]
    fn snapshot_roundtrip_and_restore_plan() {
        let snapshot = ModuleSnapshotFile {
            epoch: 555,
            mount: "magic".to_string(),
            modules: vec![
                ("a".to_string(), true),
                ("b".to_string(), false),
                ("gone".to_string(), true),
            ],
        };
        assert_eq!(ModuleSnapshotFile::parse(&snapshot.serialize()), snapshot);
        let current = vec![module("a", false, 0), module("b", true, 0)];
        let (enable, disable) = restore_plan(&snapshot, &current);
        assert_eq!(enable, vec!["a"]);
        assert_eq!(disable, vec!["b"]);
        // Already matching state changes nothing.
        let matching = vec![module("a", true, 0), module("b", false, 0)];
        assert_eq!(restore_plan(&snapshot, &matching), (vec![], vec![]));
    }

    #[test]
    fn boot_times_and_culprit_stats() {
        let times = parse_boot_times("100 42\n200 55\ngarbage\n");
        assert_eq!(times, vec![(100, 42), (200, 55)]);
        assert_eq!(trim_boot_times(&times, 1), vec![(200, 55)]);
        let incidents = parse_incidents(
            "1 all 2 0 magic magic failed-boots bad a,bad\n\
             2 all 2 0 magic magic failed-boots bad a,bad\n\
             3 new 2 0 magic magic failed-boots other other\n",
        );
        let stats = culprit_stats(&incidents, &["other".to_string()]);
        assert_eq!(
            stats,
            vec![("bad".to_string(), 2), ("other".to_string(), 2)]
        );
    }

    #[test]
    fn history_parse_ignores_garbage() {
        let history = parse_history("100 a enable\nbad line\n200 b disable\n");
        assert_eq!(history.len(), 2);
        assert_eq!(history[0].id, "a");
        assert_eq!(history[1].event, "disable");
    }

    // ---- AmbaSU31 diagnosis tests ----

    fn ev(epoch: u64, kind: &str, module: &str, stage: &str, detail: &str) -> EvidenceEvent {
        EvidenceEvent {
            epoch,
            kind: kind.to_string(),
            module: module.to_string(),
            stage: stage.to_string(),
            detail: detail.to_string(),
        }
    }

    fn diag_input<'a>(
        evidence: &'a [EvidenceEvent],
        candidates: &'a [String],
        modules: &'a [ModuleSnapshot],
        history: &'a [HistoryEvent],
        denials: &'a [(String, u32, String)],
    ) -> DiagnosisInput<'a> {
        DiagnosisInput {
            evidence,
            candidates,
            modules,
            history,
            last_good: 100,
            incident_epoch: 1000,
            denials,
            stderr: &[],
            guided_culprits: &[],
        }
    }

    #[test]
    fn evidence_roundtrip() {
        let events = vec![
            ev(10, "boot", "", "post-fs-data", "boot started"),
            ev(11, "script-start", "mod_a", "post-fs-data", ""),
            ev(12, "script-end", "mod_a", "post-fs-data", "dur=1 status=0"),
            ev(13, "watchdog", "", "zygote", "stuck 180s"),
        ];
        let content: String = events.iter().map(serialize_evidence).collect();
        assert_eq!(parse_evidence(&content), events);
        assert!(parse_evidence("garbage\n").is_empty());
    }

    #[test]
    fn hung_script_wins_high_confidence() {
        // Injector pattern: post-fs-data script started, never finished.
        let evidence = vec![
            ev(200, "script-start", "good", "post-fs-data", ""),
            ev(201, "script-end", "good", "post-fs-data", "dur=1 status=0"),
            ev(202, "script-start", "bad", "post-fs-data", ""),
        ];
        let candidates = vec!["good".to_string(), "bad".to_string()];
        let modules = vec![module("good", false, 50), module("bad", false, 50)];
        let diag = diagnose(&diag_input(&evidence, &candidates, &modules, &[], &[]));
        assert_eq!(diag.confidence, "high");
        assert_eq!(diag.suspects[0].id, "bad");
        assert!(diag.suspects[0].reasons.contains(&"hung:post-fs-data".to_string()));
        assert_eq!(diag.hung_stage, "post-fs-data");
    }

    #[test]
    fn timeout_and_exit_rank_below_hung() {
        let evidence = vec![
            ev(200, "script-start", "slow", "post-mount", ""),
            ev(380, "script-timeout", "slow", "post-mount", "dur=180"),
            ev(200, "script-start", "crasher", "post-fs-data", ""),
            ev(201, "script-end", "crasher", "post-fs-data", "dur=1 status=1"),
        ];
        let candidates = vec!["slow".to_string(), "crasher".to_string()];
        let modules = vec![module("slow", false, 50), module("crasher", false, 50)];
        let diag = diagnose(&diag_input(&evidence, &candidates, &modules, &[], &[]));
        assert_eq!(diag.suspects[0].id, "slow");
        assert_eq!(diag.suspects[1].id, "crasher");
        assert!(diag.suspects[0].reasons[0].starts_with("timeout:post-mount"));
        assert!(diag.suspects[1].reasons[0].starts_with("exit:post-fs-data:1"));
    }

    #[test]
    fn denial_spam_ranks_and_quotes() {
        let log = "avc: denied { read } for path=/data/adb/modules/spammer/x\n\
                   avc: denied { write } for path=/data/adb/modules/spammer/y\n\
                   avc: denied { read } for path=/system/bin/app_process\n";
        let candidates = vec!["spammer".to_string(), "quiet".to_string()];
        let denials = count_denials(log, &candidates);
        assert_eq!(denials.len(), 1);
        assert_eq!(denials[0].1, 2);
        let many: Vec<(String, u32, String)> =
            vec![("spammer".to_string(), 25, "avc: denied sample".to_string())];
        let modules = vec![module("spammer", false, 50), module("quiet", false, 50)];
        let diag = diagnose(&diag_input(&[], &candidates, &modules, &[], &many));
        assert_eq!(diag.suspects[0].id, "spammer");
        assert!(diag.suspects[0].reasons.contains(&"denials:25".to_string()));
        assert_eq!(diag.suspects[0].quote, "avc: denied sample");
        assert_eq!(diag.confidence, "medium");
    }

    #[test]
    fn no_evidence_is_honest() {
        let candidates = vec!["a".to_string(), "b".to_string()];
        let modules = vec![module("a", false, 50), module("b", false, 50)];
        let diag = diagnose(&diag_input(&[], &candidates, &modules, &[], &[]));
        assert_eq!(diag.confidence, "none");
        assert!(diag.suspects.is_empty());
        // Recency alone never reaches high confidence.
        let history = parse_history("500 a enable\n");
        let diag = diagnose(&diag_input(&[], &candidates, &modules, &history, &[]));
        assert_eq!(diag.suspects[0].id, "a");
        assert_eq!(diag.confidence, "low");
    }

    #[test]
    fn service_no_end_is_weak_not_hung() {
        let evidence = vec![
            ev(200, "script-start", "daemon", "service", ""),
            ev(201, "script-start", "other", "service", ""),
            ev(202, "script-end", "other", "service", "dur=1 status=0"),
        ];
        let candidates = vec!["daemon".to_string(), "other".to_string()];
        let modules = vec![module("daemon", false, 50), module("other", false, 50)];
        let diag = diagnose(&diag_input(&evidence, &candidates, &modules, &[], &[]));
        // daemon started but is not the last script event: no blame.
        assert!(diag.suspects.iter().all(|s| s.id != "daemon"));
    }

    #[test]
    fn targeted_plan_roundtrip_and_reenable() {
        let plan = TargetedPlan {
            epoch: 42,
            incident_epoch: 40,
            targets: vec!["bad".to_string()],
            status: "pending".to_string(),
        };
        assert_eq!(TargetedPlan::parse(&plan.serialize()), plan);
        let disabled = vec!["a".to_string(), "bad".to_string(), "b".to_string()];
        assert_eq!(
            targeted_reenable(&disabled, &plan.targets),
            vec!["a".to_string(), "b".to_string()]
        );
        assert_eq!(TargetedPlan::parse(""), TargetedPlan::default());
    }
}
