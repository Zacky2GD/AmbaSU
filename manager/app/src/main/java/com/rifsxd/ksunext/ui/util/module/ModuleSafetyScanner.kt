package com.rifsxd.ksunext.ui.util.module

import java.io.InputStream
import java.util.zip.ZipInputStream

/**
 * AmbaSU40: pre-install module safety scan. Pure JVM (no Android types) so
 * the shipped logic is unit-testable on the host. Reads the zip once, never
 * executes anything from it, and only reports findings - the user always
 * makes the final install decision.
 */
object ModuleSafetyScanner {

    enum class Severity { ERROR, WARNING, INFO }

    enum class Code {
        NOT_A_ZIP,
        MISSING_MODULE_PROP,
        INVALID_MODULE_ID,
        MISSING_NAME,
        ZIP_SLIP_PATH,
        DESTRUCTIVE_DELETE,
        PARTITION_WRITE,
        THERMAL_DISABLE,
        PROTECTOR_DISABLE,
        SELINUX_PERMISSIVE,
        SKIP_MOUNT_WITH_MOUNT,
        MOUNT_IN_POST_FS_DATA,
        BLOCKING_POST_FS_DATA,
        BINARY_BLOB,
        DUPLICATE_INSTALLED,
        METAMODULE_MODE_NO_METAMODULE,
        OVERLAY_WITHOUT_PROTECTOR,
        UNKNOWN_INSTALLER,
    }

    data class Finding(val severity: Severity, val code: Code, val detail: String)

    data class Report(
        val moduleId: String,
        val moduleName: String,
        val findings: List<Finding>,
    ) {
        /** Safe = nothing at WARNING or above. INFO never blocks. */
        val safe: Boolean get() = findings.none { it.severity != Severity.INFO }
    }

    private val SCRIPT_NAMES = setOf(
        "customize.sh", "post-fs-data.sh", "service.sh", "uninstall.sh",
        "action.sh", "boot-completed.sh",
    )

    private val ID_REGEX = Regex("^[a-zA-Z][a-zA-Z0-9._-]+$")

    /**
     * @param installedIds ids of currently installed modules (conflict check)
     * @param mountMode effective mount mode ("overlayfs"/"magic"/"metamodule"/"")
     * @param hasEnabledProtector whether a bootloop protector module is enabled
     */
    fun scan(
        input: InputStream,
        installedIds: Set<String> = emptySet(),
        mountMode: String = "",
        hasEnabledProtector: Boolean = true,
    ): Report {
        val findings = mutableListOf<Finding>()
        var prop: Map<String, String>? = null
        val scripts = mutableMapOf<String, String>()
        var hasOverlayFiles = false
        var hasSkipMount = false
        var hasInstaller = false
        var entries = 0

        try {
            ZipInputStream(input.buffered()).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    entries++
                    val name = entry.name.replace('\\', '/')
                    if (name.startsWith("../") || name.contains("/../") || name.startsWith("/")) {
                        findings += Finding(Severity.ERROR, Code.ZIP_SLIP_PATH, name)
                    }
                    if (!entry.isDirectory) {
                        val base = name.substringAfterLast('/')
                        when {
                            name == "module.prop" -> prop = parseProp(readCapped(zip, 64 * 1024))
                            name == "skip_mount" -> hasSkipMount = true
                            name == "META-INF/com/google/android/update-binary" -> hasInstaller = true
                            base in SCRIPT_NAMES && !name.contains('/') ->
                                scripts[base] = readCapped(zip, 256 * 1024)
                            name.startsWith("system/") || name.startsWith("vendor/") ||
                                name.startsWith("product/") || name.startsWith("system_ext/") ->
                                hasOverlayFiles = true
                            isBinaryBlob(name) ->
                                findings += Finding(Severity.WARNING, Code.BINARY_BLOB, name)
                        }
                    }
                    entry = zip.nextEntry
                }
            }
        } catch (e: Exception) {
            return Report("", "", listOf(Finding(Severity.ERROR, Code.NOT_A_ZIP, e.message ?: "")))
        }

        if (entries == 0) {
            return Report("", "", listOf(Finding(Severity.ERROR, Code.NOT_A_ZIP, "")))
        }

        val id = prop?.get("id")?.trim().orEmpty()
        val moduleName = prop?.get("name")?.trim().orEmpty()
        if (prop == null) {
            findings += Finding(Severity.ERROR, Code.MISSING_MODULE_PROP, "")
        } else {
            if (id.isEmpty() || !ID_REGEX.matches(id)) {
                findings += Finding(Severity.ERROR, Code.INVALID_MODULE_ID, id)
            }
            if (moduleName.isEmpty()) {
                findings += Finding(Severity.WARNING, Code.MISSING_NAME, id)
            }
        }
        if (!hasInstaller) {
            findings += Finding(Severity.INFO, Code.UNKNOWN_INSTALLER, "")
        }
        if (id.isNotEmpty() && id in installedIds) {
            findings += Finding(Severity.INFO, Code.DUPLICATE_INSTALLED, id)
        }

        for ((script, content) in scripts) {
            scanScript(script, content, hasSkipMount, findings)
        }

        if (mountMode == "metamodule" && hasOverlayFiles && !hasSkipMount) {
            findings += Finding(Severity.WARNING, Code.METAMODULE_MODE_NO_METAMODULE, id)
        }
        if (mountMode == "overlayfs" && hasOverlayFiles && !hasEnabledProtector) {
            findings += Finding(Severity.WARNING, Code.OVERLAY_WITHOUT_PROTECTOR, id)
        }

        return Report(id, moduleName, findings.distinctBy { it.code to it.detail })
    }

    private fun scanScript(
        script: String,
        content: String,
        hasSkipMount: Boolean,
        findings: MutableList<Finding>,
    ) {
        for (rawLine in content.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val lower = line.lowercase()

            if (Regex("""\brm\s+(-[a-z]*r[a-z]*f|-[a-z]*f[a-z]*r)\s+(/system|/vendor|/product|/data/adb|/\s|/\*|/data\s|/data/\*)""")
                    .containsMatchIn(lower)
            ) {
                findings += Finding(Severity.ERROR, Code.DESTRUCTIVE_DELETE, "$script: $line")
            }
            if (Regex("""\bdd\b[^|]*\bof=/dev/block""").containsMatchIn(lower) ||
                lower.contains("flash_image") || lower.contains("of=/dev/block/by-name")
            ) {
                findings += Finding(Severity.ERROR, Code.PARTITION_WRITE, "$script: $line")
            }
            if ((lower.contains("thermal") && (lower.contains("stop ") || lower.contains("disable") ||
                    lower.contains("chmod 000") || lower.contains("kill")))
            ) {
                findings += Finding(Severity.ERROR, Code.THERMAL_DISABLE, "$script: $line")
            }
            if (lower.contains("bootloop") && (lower.contains("disable") || lower.contains("rm ") ||
                    lower.contains("touch") && lower.contains("/disable"))
            ) {
                findings += Finding(Severity.ERROR, Code.PROTECTOR_DISABLE, "$script: $line")
            }
            if (lower.contains("setenforce 0") || lower.contains("selinux=permissive") ||
                lower.contains("androidboot.selinux=permissive")
            ) {
                findings += Finding(Severity.WARNING, Code.SELINUX_PERMISSIVE, "$script: $line")
            }
            val isMountCmd = Regex("""(^|\s|;|&&|\|\|)(mount|bind_mount)\s+\S""").containsMatchIn(lower) &&
                !lower.startsWith("echo")
            if (isMountCmd && hasSkipMount) {
                findings += Finding(
                    if (script == "post-fs-data.sh") Severity.ERROR else Severity.WARNING,
                    Code.SKIP_MOUNT_WITH_MOUNT, "$script: $line"
                )
            } else if (isMountCmd && script == "post-fs-data.sh") {
                findings += Finding(Severity.WARNING, Code.MOUNT_IN_POST_FS_DATA, "$script: $line")
            }
            if (script == "post-fs-data.sh") {
                if (lower.contains("sys.boot_completed") && lower.contains("while")) {
                    findings += Finding(Severity.ERROR, Code.BLOCKING_POST_FS_DATA, "$script: $line")
                }
                Regex("""\bsleep\s+(\d+)""").find(lower)?.let {
                    if ((it.groupValues[1].toIntOrNull() ?: 0) >= 10) {
                        findings += Finding(Severity.WARNING, Code.BLOCKING_POST_FS_DATA, "$script: $line")
                    }
                }
            }
        }
    }

    private fun isBinaryBlob(name: String): Boolean {
        val base = name.substringAfterLast('/')
        if (base.endsWith(".so") || base.endsWith(".ko")) return false // normal for modules
        return (name.startsWith("bin/") || name.contains("/bin/")) &&
            !base.endsWith(".sh") && !base.endsWith(".txt") && !base.endsWith(".prop")
    }

    private fun parseProp(text: String): Map<String, String> =
        text.lineSequence().mapNotNull { line ->
            val t = line.trim()
            if (t.isEmpty() || t.startsWith("#") || !t.contains('=')) null
            else t.substringBefore('=').trim() to t.substringAfter('=').trim()
        }.toMap()

    private fun readCapped(zip: ZipInputStream, cap: Int): String {
        val buf = ByteArray(cap)
        var total = 0
        while (total < cap) {
            val n = zip.read(buf, total, cap - total)
            if (n <= 0) break
            total += n
        }
        // Drain the rest of this entry so nextEntry stays aligned.
        val drain = ByteArray(8192)
        while (zip.read(drain) > 0) { /* discard */ }
        return String(buf, 0, total, Charsets.UTF_8)
    }
}
