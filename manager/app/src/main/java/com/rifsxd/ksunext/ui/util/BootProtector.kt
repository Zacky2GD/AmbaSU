package com.rifsxd.ksunext.ui.util

import android.content.Context
import com.topjohnwu.superuser.Shell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * AmbaSU29: manager side of the built-in bootloop protector.
 * All state lives in ksud (/data/adb/ksu/boot_protector.*); this file only
 * parses `ksud boot-protector status` output and sends config changes back
 * through the same CLI, verifying the daemon echoed success so a stale
 * ksud can never look like it applied a setting.
 */
data class BootProtectorStatus(
    val enabled: Boolean = true,
    val threshold: Int = 2,
    val action: String = "all",
    val timeoutSecs: Long = 180,
    val whitelist: List<String> = emptyList(),
    val protectLsposed: Boolean = false,
    val protectZygisk: Boolean = false,
    val failed: Int = 0,
    val pending: Boolean = false,
    val lastGood: Long = 0,
    val rescuePending: Boolean = false,
    val incidentEpoch: Long = 0,
    val incidentAction: String = "",
    val incidentFailed: Int = 0,
    val incidentDisabled: List<String> = emptyList(),
    val incidentFellBack: Boolean = false,
    val incidentMountFrom: String = "",
    val incidentMountTo: String = "",
    val incidentReason: String = "",
    val trials: Map<String, String> = emptyMap(),
    val history: List<ModuleHistoryEvent> = emptyList(),
    val loaded: Boolean = false,
    // AmbaSU30 conclusion flow
    val incidentSuspect: String = "",
    val guidedPlan: String = "",
    val guidedQueue: List<String> = emptyList(),
    val guidedCurrent: String = "",
    val guidedVerdicts: List<Pair<String, String>> = emptyList(),
    val snapshotEpoch: Long = 0,
    val snapshotMount: String = "",
    val snapshotModules: Int = 0,
    val incidentHistory: List<IncidentRecord> = emptyList(),
    val culpritStats: List<Pair<String, Int>> = emptyList(),
    val bootTimes: List<Pair<Long, Long>> = emptyList(),
    // AmbaSU31 log-driven diagnosis
    val diagConfidence: String = "none",
    val diagHungStage: String = "",
    val diagMountError: String = "",
    val diagSuspects: List<SuspectDiagnosis> = emptyList(),
    val targetedTargets: List<String> = emptyList(),
    val targetedStatus: String = "",
) {
    val guidedActive: Boolean
        get() = guidedPlan == "guided" && (guidedQueue.isNotEmpty() || guidedCurrent.isNotEmpty())
}

data class IncidentRecord(
    val epoch: Long,
    val action: String,
    val failed: Int,
    val disabled: List<String>,
    val fellBack: Boolean,
    val mountFrom: String,
    val mountTo: String,
    val reason: String,
    val suspect: String,
)

data class ModuleHistoryEvent(val epoch: Long, val id: String, val event: String)

/** AmbaSU31: one ranked suspect from log evidence (ksud diagnose). */
data class SuspectDiagnosis(
    val id: String,
    val score: Int,
    val reasons: List<String> = emptyList(),
    val quote: String = "",
)

data class BootProtectorSimulation(
    val wouldTriggerNextFailure: Boolean = false,
    val action: String = "all",
    val disable: List<String> = emptyList(),
    val fellBack: Boolean = false,
    val mountFrom: String = "",
    val mountTo: String = "",
)

data class ProtectorModule(val id: String, val name: String, val enabled: Boolean)

private fun parseKeyValues(lines: List<String>): Map<String, String> =
    lines.mapNotNull { line ->
        val idx = line.indexOf('=')
        if (idx <= 0) null else line.substring(0, idx).trim() to line.substring(idx + 1).trim()
    }.toMap()

private fun daemonPath(): String = "/data/adb/ksud"

private fun runKsud(args: String): Pair<Boolean, List<String>> {
    val out = ArrayList<String>()
    val result = Shell.cmd("${daemonPath()} $args").to(out, null).exec()
    return result.isSuccess to out
}

suspend fun getBootProtectorStatus(): BootProtectorStatus = withContext(Dispatchers.IO) {
    runCatching {
        val (ok, out) = runKsud("boot-protector status")
        if (!ok) return@runCatching BootProtectorStatus()
        val kv = parseKeyValues(out)
        if (!kv.containsKey("enabled")) return@runCatching BootProtectorStatus()
        val trials = out.mapNotNull { line ->
            val v = line.removePrefix("trial=").takeIf { it != line } ?: return@mapNotNull null
            val (id, state) = v.split(":", limit = 2).let {
                if (it.size == 2) it[0] to it[1] else return@mapNotNull null
            }
            id to state
        }.toMap()
        val history = out.mapNotNull { line ->
            val v = line.removePrefix("hist=").takeIf { it != line } ?: return@mapNotNull null
            val parts = v.split(" ")
            if (parts.size < 3) null
            else ModuleHistoryEvent(parts[0].toLongOrNull() ?: 0, parts[1], parts[2])
        }
        BootProtectorStatus(
            enabled = kv["enabled"] == "1",
            threshold = kv["threshold"]?.toIntOrNull() ?: 2,
            action = kv["action"] ?: "all",
            timeoutSecs = kv["timeout"]?.toLongOrNull() ?: 180,
            whitelist = kv["whitelist"].orEmpty().split(",").filter { it.isNotBlank() },
            protectLsposed = kv["protect_lsposed"] == "1",
            protectZygisk = kv["protect_zygisk"] == "1",
            failed = kv["failed"]?.toIntOrNull() ?: 0,
            pending = kv["pending"] == "1",
            lastGood = kv["last_good"]?.toLongOrNull() ?: 0,
            rescuePending = kv["rescue_pending"] == "1",
            incidentEpoch = kv["incident_epoch"]?.toLongOrNull() ?: 0,
            incidentAction = kv["incident_action"].orEmpty(),
            incidentFailed = kv["incident_failed"]?.toIntOrNull() ?: 0,
            incidentDisabled = kv["incident_disabled"].orEmpty()
                .split(",").filter { it.isNotBlank() },
            incidentFellBack = kv["incident_fell_back"] == "1",
            incidentMountFrom = kv["incident_mount_from"].orEmpty(),
            incidentMountTo = kv["incident_mount_to"].orEmpty(),
            incidentReason = kv["incident_reason"].orEmpty(),
            trials = trials,
            history = history,
            loaded = true,
            incidentSuspect = kv["incident_suspect"].orEmpty(),
            guidedPlan = kv["guided_plan"].orEmpty(),
            guidedQueue = kv["guided_queue"].orEmpty()
                .split(",").filter { it.isNotBlank() },
            guidedCurrent = kv["guided_current"].orEmpty(),
            guidedVerdicts = kv["guided_verdicts"].orEmpty()
                .split(",").filter { it.contains(":") }
                .map { it.substringBefore(":") to it.substringAfter(":") },
            snapshotEpoch = kv["snapshot_epoch"]?.toLongOrNull() ?: 0,
            snapshotMount = kv["snapshot_mount"].orEmpty(),
            snapshotModules = kv["snapshot_modules"]?.toIntOrNull() ?: 0,
            incidentHistory = out.mapNotNull { line ->
                val v = line.removePrefix("incident_hist=")
                    .takeIf { it != line } ?: return@mapNotNull null
                val p = v.split(" ")
                if (p.size < 9) return@mapNotNull null
                fun undash(x: String) = if (x == "-") "" else x
                IncidentRecord(
                    epoch = p[0].toLongOrNull() ?: 0,
                    action = undash(p[1]),
                    failed = p[2].toIntOrNull() ?: 0,
                    fellBack = p[3] == "1",
                    mountFrom = undash(p[4]),
                    mountTo = undash(p[5]),
                    reason = undash(p[6]),
                    suspect = undash(p[7]),
                    disabled = if (p[8] == "-") emptyList()
                    else p[8].split(",").filter { it.isNotBlank() },
                )
            },
            culpritStats = out.mapNotNull { line ->
                val v = line.removePrefix("culprit_stat=")
                    .takeIf { it != line } ?: return@mapNotNull null
                val count = v.substringAfterLast(":").toIntOrNull()
                    ?: return@mapNotNull null
                v.substringBeforeLast(":") to count
            },
            diagConfidence = kv["diag_confidence"] ?: "none",
            diagHungStage = kv["diag_hung_stage"].orEmpty(),
            diagMountError = kv["diag_mount_error"].orEmpty(),
            diagSuspects = run {
                val scores = out.mapNotNull { line ->
                    val v = line.removePrefix("diag_suspect=")
                        .takeIf { it != line } ?: return@mapNotNull null
                    val score = v.substringAfterLast(":").toIntOrNull()
                        ?: return@mapNotNull null
                    v.substringBeforeLast(":") to score
                }
                scores.map { (id, score) ->
                    SuspectDiagnosis(
                        id = id,
                        score = score,
                        reasons = out.mapNotNull { line ->
                            val v = line.removePrefix("diag_reason=$id:")
                                .takeIf { it != line } ?: return@mapNotNull null
                            v
                        },
                        quote = out.firstOrNull { it.startsWith("diag_quote=$id:") }
                            ?.removePrefix("diag_quote=$id:").orEmpty(),
                    )
                }
            },
            targetedTargets = kv["targeted_targets"].orEmpty()
                .split(",").filter { it.isNotBlank() },
            targetedStatus = kv["targeted_status"].orEmpty(),
            bootTimes = out.mapNotNull { line ->
                val v = line.removePrefix("boottime=")
                    .takeIf { it != line } ?: return@mapNotNull null
                val epoch = v.substringBefore(":").toLongOrNull()
                    ?: return@mapNotNull null
                val duration = v.substringAfter(":").toLongOrNull()
                    ?: return@mapNotNull null
                epoch to duration
            },
        )
    }.getOrDefault(BootProtectorStatus())
}

fun setBootProtectorConfig(pairs: Map<String, String>): Boolean {
    val args = pairs.entries.joinToString(" ") { (k, v) ->
        require(k.matches(Regex("[a-z_]+"))) { "bad key" }
        require(v.matches(Regex("[A-Za-z0-9_,.-]*"))) { "bad value" }
        "$k=$v"
    }
    val (ok, out) = runKsud("boot-protector set $args")
    return ok && out.any { it.trim() == "ok" }
}

suspend fun simulateBootProtector(): BootProtectorSimulation? = withContext(Dispatchers.IO) {
    runCatching {
        val (ok, out) = runKsud("boot-protector simulate")
        if (!ok) return@runCatching null
        val kv = parseKeyValues(out)
        BootProtectorSimulation(
            wouldTriggerNextFailure = kv["would_trigger_next_failure"] == "1",
            action = kv["action"] ?: "all",
            disable = kv["disable"].orEmpty().split(",").filter { it.isNotBlank() },
            fellBack = kv["fell_back"] == "1",
            mountFrom = kv["mount_from"].orEmpty(),
            mountTo = kv["mount_to"].orEmpty(),
        )
    }.getOrNull()
}

fun clearBootProtectorLog(): Boolean {
    val (ok, out) = runKsud("boot-protector clear-log")
    return ok && out.any { it.trim() == "ok" }
}

fun ackBootProtectorRescue(): Boolean {
    val (ok, out) = runKsud("boot-protector ack-rescue")
    return ok && out.any { it.trim() == "ok" }
}

fun setModuleTrial(id: String, trial: Boolean): Boolean {
    require(id.matches(Regex("[A-Za-z0-9._-]+"))) { "bad module id" }
    val cmd = if (trial) "boot-protector trial $id" else "boot-protector untrial $id"
    val (ok, out) = runKsud(cmd)
    return ok && out.any { it.trim() == "ok" }
}

/** Disables recently changed modules; returns the disabled ids (may be empty). */
fun prepareSafeReboot(): List<String>? {
    val (ok, out) = runKsud("boot-protector safe-reboot")
    if (!ok) return null
    val line = out.firstOrNull { it.startsWith("disabled=") } ?: return null
    return line.removePrefix("disabled=").split(",").filter { it.isNotBlank() }
}

suspend fun listProtectorModules(): List<ProtectorModule> = withContext(Dispatchers.IO) {
    runCatching {
        val array = JSONArray(listModules())
        buildList {
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val id = obj.optString("id")
                if (id.isBlank()) continue
                add(
                    ProtectorModule(
                        id = id,
                        name = obj.optString("name").ifBlank { id },
                        enabled = obj.optString("enabled") == "true",
                    )
                )
            }
        }.sortedBy { it.name.lowercase() }
    }.getOrDefault(emptyList())
}

/**
 * Diagnostics zip for sending to support: protector status/history/incident,
 * module list, mount mode, and ksud boot logs. Read-only collection.
 */
suspend fun buildDiagnosticsZip(context: Context): File? = withContext(Dispatchers.IO) {
    runCatching {
        val dir = File(context.cacheDir, "diagnostics").apply { mkdirs() }
        val zipFile = File(dir, "ambasu-diagnostics.zip")
        val sections = linkedMapOf<String, String>()
        sections["boot-protector-status.txt"] =
            runKsud("boot-protector status").second.joinToString("\n")
        sections["boot-protector-simulate.txt"] =
            runKsud("boot-protector simulate").second.joinToString("\n")
        sections["modules.json"] = listModules()
        sections["mount-mode.txt"] = runKsud("mount-mode get").second.joinToString("\n")
        // Root-readable logs, capped so the zip stays sendable.
        val logFiles = listOf(
            "/data/adb/ksu/boot_protector.log",
            "/data/adb/ksu/boot_incident_evidence.log",
            "/data/adb/ksu/boot_evidence.prev.log",
            "/data/adb/ksu/boot_evidence.log",
            "/data/adb/ksu/boot_diagnosis.txt",
            "/data/adb/ksu/module_history.log",
            "/data/adb/ksu/log/logcat.log",
            "/data/adb/ksu/log/logcat.old.log",
            "/data/adb/ksu/log/dmesg.log",
            "/data/adb/ksu/log/dmesg.old.log",
        )
        for (path in logFiles) {
            val out = ArrayList<String>()
            Shell.cmd("tail -c 262144 '$path' 2>/dev/null").to(out, null).exec()
            if (out.isNotEmpty()) {
                sections[path.substringAfterLast('/')] = out.joinToString("\n")
            }
        }
        // AmbaSU31: human-readable summary next to the raw logs.
        val translator = logTranslator(context, emptyMap())
        val humanLines = listOf(
            "boot_incident_evidence.log",
            "boot_evidence.prev.log",
            "boot_protector.log",
        ).flatMap { sections[it]?.lines().orEmpty() }
        if (humanLines.isNotEmpty()) {
            sections["human-summary.txt"] = translator.humanSummary(humanLines)
        }
        ZipOutputStream(zipFile.outputStream().buffered()).use { zip ->
            for ((name, content) in sections) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray())
                zip.closeEntry()
            }
        }
        zipFile
    }.getOrNull()
}

// ---- AmbaSU30 conclusion flow commands ----

private fun validId(id: String): Boolean = id.matches(Regex("[A-Za-z0-9._-]+"))

/** Start guided re-enable; suspect should be last in [ids]. */
fun guideStart(ids: List<String>): Boolean {
    require(ids.all { validId(it) }) { "bad module id" }
    val (ok, out) = runKsud("boot-protector guide-start ${ids.joinToString(",")}")
    return ok && out.any { it.trim() == "ok" }
}

/** Enable next guided module as one-boot trial; returns its id or null. */
fun guideNext(): String? {
    val (ok, out) = runKsud("boot-protector guide-next")
    if (!ok || out.none { it.trim() == "ok" }) return null
    return out.firstOrNull { it.startsWith("next=") }
        ?.removePrefix("next=")?.takeIf { it.isNotBlank() }
}

fun guideStop(): Boolean {
    val (ok, out) = runKsud("boot-protector guide-stop")
    return ok && out.any { it.trim() == "ok" }
}

fun guideKeep(): Boolean {
    val (ok, out) = runKsud("boot-protector guide-keep")
    return ok && out.any { it.trim() == "ok" }
}

/** Re-enable incident modules except [suspect]; returns enabled ids. */
fun guideExcept(suspect: String): List<String>? {
    require(suspect.isEmpty() || validId(suspect)) { "bad module id" }
    val (ok, out) = runKsud("boot-protector guide-except $suspect")
    if (!ok || out.none { it.trim() == "ok" }) return null
    return out.firstOrNull { it.startsWith("enabled=") }
        ?.removePrefix("enabled=")?.split(",")?.filter { it.isNotBlank() }
        ?: emptyList()
}

fun snapshotModulesNow(): Boolean {
    val (ok, out) = runKsud("boot-protector snapshot")
    return ok && out.any { it.trim() == "ok" }
}

/** Restore last-known-good snapshot; returns (enabled, disabled). */
fun restoreModuleSnapshot(): Pair<List<String>, List<String>>? {
    val (ok, out) = runKsud("boot-protector restore-snapshot")
    if (!ok || out.none { it.trim() == "ok" }) return null
    fun ids(prefix: String) = out.firstOrNull { it.startsWith(prefix) }
        ?.removePrefix(prefix)?.split(",")?.filter { it.isNotBlank() }
        ?: emptyList()
    return ids("enabled=") to ids("disabled=")
}

/** Tail of the protector log for the conclusion "view full log" page. */
suspend fun readProtectorLog(): String = withContext(Dispatchers.IO) {
    runCatching {
        val out = ArrayList<String>()
        Shell.cmd("tail -c 65536 /data/adb/ksu/boot_protector.log 2>/dev/null")
            .to(out, null).exec()
        out.joinToString("\n")
    }.getOrDefault("")
}

/**
 * AmbaSU31: merged raw log lines for the translator viewer — incident
 * evidence bundle first, then protector log, epoch-sorted when possible.
 */
suspend fun readBootLogLines(): List<String> = withContext(Dispatchers.IO) {
    runCatching {
        val lines = ArrayList<String>()
        for (path in listOf(
            "/data/adb/ksu/boot_incident_evidence.log",
            "/data/adb/ksu/boot_evidence.prev.log",
            "/data/adb/ksu/boot_protector.log",
        )) {
            val out = ArrayList<String>()
            Shell.cmd("tail -c 65536 '$path' 2>/dev/null").to(out, null).exec()
            lines += out
        }
        lines.filter { it.isNotBlank() }
            .sortedBy { it.substringBefore(" ").toLongOrNull() ?: Long.MAX_VALUE }
    }.getOrDefault(emptyList())
}

/** AmbaSU31 targeted plan: keep [ids] disabled, rest of incident returns. */
fun targetedDisable(ids: List<String>): Boolean {
    require(ids.all { validId(it) }) { "bad module id" }
    val (ok, out) = runKsud("boot-protector targeted-disable ${ids.joinToString(",")}")
    return ok && out.any { it.trim() == "ok" }
}

enum class PreviewScenario { HUNG, SELINUX, NONE }

/** Fake incident so the conclusion flow can be previewed safely. */
fun previewConclusionStatus(
    scenario: PreviewScenario = PreviewScenario.HUNG,
): BootProtectorStatus {
    val now = System.currentTimeMillis() / 1000
    return BootProtectorStatus(
        loaded = true,
        rescuePending = true,
        incidentEpoch = now - 3600,
        incidentAction = "all",
        incidentFailed = 2,
        incidentDisabled = listOf(
            "zygisk_lsposed", "oneui_privapp_injector", "zyrex", "integrity-box",
        ),
        incidentMountFrom = "overlayfs",
        incidentMountTo = "magic",
        incidentReason = "failed-boots",
        incidentSuspect = "oneui_privapp_injector",
        lastGood = now - 86400,
        diagConfidence = when (scenario) {
            PreviewScenario.HUNG -> "high"
            PreviewScenario.SELINUX -> "medium"
            PreviewScenario.NONE -> "none"
        },
        diagHungStage = if (scenario == PreviewScenario.HUNG) "post-fs-data" else "",
        diagSuspects = when (scenario) {
            PreviewScenario.HUNG -> listOf(
                SuspectDiagnosis(
                    "oneui_privapp_injector", 135,
                    listOf("hung:post-fs-data", "recent", "freshest"),
                ),
                SuspectDiagnosis("zyrex", 25, listOf("recent")),
            )
            PreviewScenario.SELINUX -> listOf(
                SuspectDiagnosis(
                    "integrity-box", 60,
                    listOf("denials:25", "stderr:6"),
                    quote = "avc: denied { read } for path=/data/adb/modules/integrity-box/hosts",
                ),
                SuspectDiagnosis("oneui_privapp_injector", 35, listOf("recent", "freshest")),
            )
            PreviewScenario.NONE -> emptyList()
        },
    )
}

/** Fake raw log lines matching a preview scenario, for the log viewer. */
fun previewLogLines(scenario: PreviewScenario): List<String> {
    val t = System.currentTimeMillis() / 1000 - 3600
    return when (scenario) {
        PreviewScenario.HUNG -> listOf(
            "$t boot - post-fs-data boot started",
            "${t + 2} script-start zygisk_lsposed post-fs-data",
            "${t + 3} script-end zygisk_lsposed post-fs-data dur=1 status=0",
            "${t + 3} script-start oneui_privapp_injector post-fs-data",
            "${t + 183} watchdog - post-fs-data stuck 180s zygote=running bootanim=running",
            "${t + 183} watchdog: no boot_completed within 180s stage=post-fs-data (failed=2/2)",
            "${t + 190} RESCUE action=all failed=2 disabled=[zygisk_lsposed,oneui_privapp_injector,zyrex,integrity-box] fell_back=0 mount overlayfs->magic reason=watchdog-timeout",
            "${t + 190} diagnosis: confidence=high top suspect oneui_privapp_injector score=135 reasons=[hung:post-fs-data,recent,freshest]",
            "some totally unknown kernel line xyzzy",
        )
        PreviewScenario.SELINUX -> listOf(
            "$t boot - post-fs-data boot started",
            "${t + 5} script-start integrity-box service",
            "${t + 6} script-end integrity-box service dur=1 status=0",
            "avc: denied { read } for path=/data/adb/modules/integrity-box/hosts scontext=u:r:zygote:s0",
            "avc: denied { write } for path=/data/adb/modules/integrity-box/hosts scontext=u:r:zygote:s0",
            "${t + 190} RESCUE action=all failed=2 disabled=[zygisk_lsposed,oneui_privapp_injector,zyrex,integrity-box] fell_back=0 mount overlayfs->magic reason=failed-boots",
            "${t + 190} diagnosis: confidence=medium top suspect integrity-box score=60 reasons=[denials:25,stderr:6]",
        )
        PreviewScenario.NONE -> listOf(
            "$t boot - post-fs-data boot started",
            "${t + 40} stage - boot-completed boot completed",
            "${t + 190} RESCUE action=all failed=2 disabled=[zygisk_lsposed,oneui_privapp_injector,zyrex,integrity-box] fell_back=0 mount overlayfs->magic reason=failed-boots",
            "${t + 190} diagnosis: no clear culprit in log evidence",
        )
    }
}
