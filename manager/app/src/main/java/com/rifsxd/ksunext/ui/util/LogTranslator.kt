package com.rifsxd.ksunext.ui.util

/**
 * AmbaSU31: literal log -> human readable translator.
 *
 * Pure Kotlin (no Android deps) so it is host-testable. The UI supplies
 * localized templates by key (`ambasu_log_*` string resources, EN + ID);
 * unknown lines fall back to the raw text flagged unrecognized — the
 * translator never invents meaning for a line it does not know.
 */
enum class LogSeverity { INFO, WARN, ERROR }

data class TranslatedLine(
    val raw: String,
    val human: String,
    val epoch: Long = 0,
    val module: String = "",
    val recognized: Boolean = false,
    val severity: LogSeverity = LogSeverity.INFO,
)

class LogTranslator(
    private val strings: (key: String, args: List<String>) -> String,
    private val names: Map<String, String> = emptyMap(),
) {
    private fun nameOf(id: String): String = names[id] ?: id

    private fun stageLabel(stage: String): String = strings(
        when (stage) {
            "post-fs-data" -> "ambasu_log_stage_post_fs_data"
            "post-mount" -> "ambasu_log_stage_post_mount"
            "service" -> "ambasu_log_stage_service"
            "boot-completed" -> "ambasu_log_stage_boot_completed"
            "mount" -> "ambasu_log_stage_mount"
            "zygote" -> "ambasu_log_stage_zygote"
            "bootanim" -> "ambasu_log_stage_bootanim"
            "late-boot" -> "ambasu_log_stage_late_boot"
            else -> "ambasu_log_stage_unknown"
        },
        listOf(stage),
    )

    private fun detailNum(detail: String, key: String): String =
        detail.split(" ").firstOrNull { it.startsWith("$key=") }
            ?.substringAfter("=") ?: "?"

    fun translate(rawLine: String): TranslatedLine {
        val raw = rawLine.trim()
        if (raw.isEmpty()) return TranslatedLine(raw, raw)

        // SELinux denial (logcat/dmesg shape, no epoch prefix we trust).
        if (raw.contains("avc:") && raw.contains("denied")) {
            val module = Regex("/modules/([A-Za-z0-9._-]+)/").find(raw)
                ?.groupValues?.get(1).orEmpty()
            val action = Regex("denied \\{ ([^}]+) \\}").find(raw)
                ?.groupValues?.get(1)?.trim().orEmpty()
            return if (module.isNotEmpty()) {
                TranslatedLine(
                    raw = raw,
                    human = strings(
                        "ambasu_log_denial_module",
                        listOf(nameOf(module), action),
                    ),
                    module = module,
                    recognized = true,
                    severity = LogSeverity.WARN,
                )
            } else {
                TranslatedLine(
                    raw = raw,
                    human = strings("ambasu_log_denial_system", listOf(action)),
                    recognized = true,
                    severity = LogSeverity.WARN,
                )
            }
        }

        // Epoch-prefixed lines: evidence log and protector log.
        val epoch = raw.substringBefore(" ").toLongOrNull()
        if (epoch != null && epoch > 1_000_000_000) {
            val rest = raw.substringAfter(" ")
            translateEvidence(raw, epoch, rest)?.let { return it }
            translateProtector(raw, epoch, rest)?.let { return it }
        }

        // Crown / mount-mode / generic mount lines without epoch.
        translateLoose(raw)?.let { return it }

        return TranslatedLine(
            raw = raw,
            human = raw,
            recognized = false,
            severity = if (raw.contains("error", true) || raw.contains("failed", true)) {
                LogSeverity.ERROR
            } else {
                LogSeverity.INFO
            },
        )
    }

    private fun translateEvidence(
        raw: String,
        epoch: Long,
        rest: String,
    ): TranslatedLine? {
        val parts = rest.split(" ", limit = 4)
        if (parts.size < 3) return null
        val (kind, moduleRaw, stage) = Triple(parts[0], parts[1], parts[2])
        val detail = parts.getOrElse(3) { "" }
        val module = if (moduleRaw == "-") "" else moduleRaw
        val name = nameOf(module)
        fun line(key: String, args: List<String>, severity: LogSeverity) =
            TranslatedLine(raw, strings(key, args), epoch, module, true, severity)
        return when (kind) {
            "boot" -> line(
                "ambasu_log_boot_started",
                listOf(stageLabel(stage)),
                LogSeverity.INFO,
            )
            "script-start" -> line(
                "ambasu_log_script_started",
                listOf(name, stage, stageLabel(stage)),
                LogSeverity.INFO,
            )
            "script-end" -> {
                val dur = detailNum(detail, "dur")
                val status = detailNum(detail, "status")
                when {
                    status == "0" -> line(
                        "ambasu_log_script_ok",
                        listOf(name, stage, dur),
                        LogSeverity.INFO,
                    )
                    status.startsWith("-") -> line(
                        "ambasu_log_script_killed",
                        listOf(name, stage, status.removePrefix("-")),
                        LogSeverity.ERROR,
                    )
                    else -> line(
                        "ambasu_log_script_exit",
                        listOf(name, stage, status, dur),
                        LogSeverity.ERROR,
                    )
                }
            }
            "script-timeout" -> line(
                "ambasu_log_script_hung",
                listOf(name, stage, detailNum(detail, "dur")),
                LogSeverity.ERROR,
            )
            "mount-start" -> line(
                "ambasu_log_mount_started",
                listOf(detail.ifBlank { "?" }),
                LogSeverity.INFO,
            )
            "mount-end" -> line(
                "ambasu_log_mount_ok",
                listOf(detailNum(detail, "mode")),
                LogSeverity.INFO,
            )
            "mount-error" -> if (module.isNotEmpty()) {
                line(
                    "ambasu_log_mount_error_module",
                    listOf(name),
                    LogSeverity.ERROR,
                )
            } else {
                line(
                    "ambasu_log_mount_error",
                    listOf(detailNum(detail, "mode")),
                    LogSeverity.ERROR,
                )
            }
            "watchdog" -> line(
                "ambasu_log_watchdog",
                listOf(
                    detail.substringAfter("stuck ").substringBefore("s")
                        .ifBlank { "?" },
                    stageLabel(stage),
                ),
                LogSeverity.ERROR,
            )
            "stage" -> if (stage == "boot-completed") {
                line("ambasu_log_boot_completed", emptyList(), LogSeverity.INFO)
            } else {
                line(
                    "ambasu_log_stage_reached",
                    listOf(stageLabel(stage)),
                    LogSeverity.INFO,
                )
            }
            else -> null
        }
    }

    private fun translateProtector(
        raw: String,
        epoch: Long,
        rest: String,
    ): TranslatedLine? {
        fun line(
            key: String,
            args: List<String> = emptyList(),
            module: String = "",
            severity: LogSeverity = LogSeverity.INFO,
        ) = TranslatedLine(raw, strings(key, args), epoch, module, true, severity)

        return when {
            rest.startsWith("RESCUE") -> {
                val disabled = Regex("disabled=\\[([^]]*)]").find(rest)
                    ?.groupValues?.get(1).orEmpty()
                val count = disabled.split(",").filter { it.isNotBlank() }.size
                val reason = Regex("reason=([a-z-]+)").find(rest)
                    ?.groupValues?.get(1).orEmpty()
                line(
                    "ambasu_log_rescue",
                    listOf(count.toString(), reason),
                    severity = LogSeverity.ERROR,
                )
            }
            rest.startsWith("previous boot never completed") -> {
                val failed = Regex("failed=(\\d+)/(\\d+)").find(rest)
                line(
                    "ambasu_log_boot_failed",
                    listOf(
                        failed?.groupValues?.get(1) ?: "?",
                        failed?.groupValues?.get(2) ?: "?",
                    ),
                    severity = LogSeverity.WARN,
                )
            }
            rest.startsWith("watchdog: no boot_completed") -> {
                val secs = Regex("within (\\d+)s").find(rest)?.groupValues?.get(1) ?: "?"
                val stage = Regex("stage=([a-z-]+)").find(rest)?.groupValues?.get(1) ?: ""
                line(
                    "ambasu_log_watchdog",
                    listOf(secs, stageLabel(stage)),
                    severity = LogSeverity.ERROR,
                )
            }
            rest.startsWith("watchdog: rebooting") ->
                line("ambasu_log_watchdog_reboot", severity = LogSeverity.ERROR)
            rest.startsWith("boot marker written") ->
                line("ambasu_log_marker")
            rest.startsWith("boot completed") ->
                line("ambasu_log_boot_completed")
            rest.startsWith("suspected culprit:") -> {
                val id = rest.substringAfter(":").trim()
                line(
                    "ambasu_log_suspect",
                    listOf(nameOf(id)),
                    module = id,
                    severity = LogSeverity.WARN,
                )
            }
            rest.startsWith("diagnosis: confidence=") -> {
                val confidence = Regex("confidence=([a-z]+)").find(rest)
                    ?.groupValues?.get(1) ?: "?"
                val top = Regex("top suspect (\\S+)").find(rest)
                    ?.groupValues?.get(1).orEmpty()
                if (top.isNotEmpty()) {
                    line(
                        "ambasu_log_diagnosis",
                        listOf(confidence, nameOf(top)),
                        module = top,
                        severity = LogSeverity.WARN,
                    )
                } else {
                    line("ambasu_log_diagnosis_none", listOf(confidence))
                }
            }
            rest.startsWith("diagnosis: no clear culprit") ->
                line("ambasu_log_diagnosis_none", listOf("none"))
            rest.startsWith("evidence:") -> {
                val id = rest.removePrefix("evidence:").trim().substringBefore(" ")
                val stage = Regex("(post-fs-data|post-mount|service)\\.sh").find(rest)
                    ?.groupValues?.get(1) ?: ""
                val secs = Regex("after (\\d+)s").find(rest)?.groupValues?.get(1) ?: "?"
                line(
                    "ambasu_log_script_hung",
                    listOf(nameOf(id), stage, secs),
                    module = id,
                    severity = LogSeverity.ERROR,
                )
            }
            rest.startsWith("guided re-enable:") && rest.contains("broke the boot") -> {
                val id = rest.removePrefix("guided re-enable:").trim()
                    .substringBefore(" ")
                line(
                    "ambasu_log_guided_culprit",
                    listOf(nameOf(id)),
                    module = id,
                    severity = LogSeverity.ERROR,
                )
            }
            rest.startsWith("guided re-enable:") && rest.contains("booted fine") -> {
                val id = rest.removePrefix("guided re-enable:").trim()
                    .substringBefore(" ")
                line(
                    "ambasu_log_guided_ok",
                    listOf(nameOf(id)),
                    module = id,
                )
            }
            rest.startsWith("guided re-enable: trialing") -> {
                val id = rest.substringAfter("trialing ").substringBefore(" ")
                line(
                    "ambasu_log_guided_trial",
                    listOf(nameOf(id)),
                    module = id,
                )
            }
            rest.startsWith("guided re-enable started") ->
                line("ambasu_log_guided_started")
            rest.startsWith("guided re-enable stopped") ->
                line("ambasu_log_guided_stopped")
            rest.startsWith("targeted plan confirmed") -> {
                val ids = Regex("\\[([^]]*)]").find(rest)?.groupValues?.get(1).orEmpty()
                line(
                    "ambasu_log_targeted_confirmed",
                    listOf(ids.split(",").joinToString(", ") { nameOf(it.trim()) }),
                )
            }
            rest.startsWith("targeted plan failed") -> {
                val ids = Regex("\\[([^]]*)]").find(rest)?.groupValues?.get(1).orEmpty()
                line(
                    "ambasu_log_targeted_failed",
                    listOf(ids.split(",").joinToString(", ") { nameOf(it.trim()) }),
                    severity = LogSeverity.ERROR,
                )
            }
            rest.startsWith("conclusion targeted:") ->
                line("ambasu_log_targeted_chosen")
            rest.startsWith("conclusion: keep") ->
                line("ambasu_log_keep_chosen")
            rest.startsWith("conclusion: re-enabled") ->
                line("ambasu_log_except_chosen")
            rest.startsWith("trial armed for") -> {
                val id = rest.substringAfter("trial armed for ").substringBefore(" ")
                line("ambasu_log_trial_armed", listOf(nameOf(id)), module = id)
            }
            rest.startsWith("trial modules expired") ->
                line("ambasu_log_trial_expired")
            rest.startsWith("safe reboot prepared") ->
                line("ambasu_log_safe_reboot")
            rest.startsWith("module snapshot saved") ->
                line("ambasu_log_snapshot_saved")
            rest.startsWith("snapshot restored") ->
                line("ambasu_log_snapshot_restored")
            rest.startsWith("safe mode boot") ->
                line("ambasu_log_safe_mode")
            rest.startsWith("disabled in config") ->
                line("ambasu_log_protector_off")
            rest.startsWith("config updated") ->
                line("ambasu_log_config_updated")
            else -> null
        }
    }

    private fun translateLoose(raw: String): TranslatedLine? {
        fun line(key: String, args: List<String> = emptyList(), severity: LogSeverity) =
            TranslatedLine(raw, strings(key, args), 0, "", true, severity)
        return when {
            raw.contains("manager crown", true) || raw.contains("Crowning manager") ->
                line("ambasu_log_crown", severity = LogSeverity.INFO)
            raw.contains("mount mode:", true) -> {
                val mode = raw.substringAfterLast(":").trim().substringBefore(" ")
                line("ambasu_log_mount_mode", listOf(mode), LogSeverity.INFO)
            }
            raw.contains("overlay", true) && raw.contains("failed", true) ->
                line("ambasu_log_mount_error", listOf("overlayfs"), LogSeverity.ERROR)
            raw.contains("magic mount", true) && raw.contains("failed", true) ->
                line("ambasu_log_mount_error", listOf("magic"), LogSeverity.ERROR)
            else -> null
        }
    }

    /** Human summary for diagnostics export: one sentence per line. */
    fun humanSummary(rawLines: List<String>): String =
        rawLines.filter { it.isNotBlank() }.joinToString("\n") { raw ->
            val t = translate(raw)
            if (t.recognized) t.human else "[?] ${t.raw}"
        }
}
