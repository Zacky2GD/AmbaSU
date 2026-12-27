package com.rifsxd.ksunext.ui.util.module

/**
 * AmbaSU22: module conflict detection.
 *
 * Pure logic, no Android dependencies: the collector (ConflictCollector)
 * feeds parsed [ModuleSnapshot]s in, [detect] returns the conflicts.
 * Keeping this file Android-free lets the exact shipped logic run in a
 * JVM fixture harness before delivery.
 *
 * The checks mirror how ksud actually mounts modules at boot
 * (userspace/ksud/src/mount.rs + metamodule.rs):
 * - a module is a metamodule when module.prop has metamodule=1/true
 * - effective mount mode: explicit /data/adb/ksu/mount_mode wins, else
 *   metamodule when one is installed, else overlayfs
 * - disabled / remove-flagged modules are not mounted
 * - skip_mount modules are excluded from engine mounting, so a
 *   skip_mount module that mounts things itself in post-fs-data.sh
 *   runs its own mounts before the engine and can stall the splash
 *   screen (the 2026-12-20 bootloop pattern)
 */

enum class ConflictSeverity { ERROR, WARNING, INFO }

enum class ConflictType {
    MULTIPLE_METAMODULES,
    OVERLAPPING_FILES,
    SELF_MOUNT_POSTFSDATA,
    SELF_MOUNT_SERVICE,
    MULTIPLE_ZYGISK,
    OVERLAY_NEVER_MOUNTS,
    OVERLAYFS_NO_PROTECTOR,
    REMOVE_PENDING,
    DUPLICATE_ID,
    ID_MISMATCH,
    BLOCKING_POSTFSDATA,
}

data class ModuleSnapshot(
    /** Directory name under /data/adb/modules (the id ksud mounts by). */
    val dirId: String,
    /** id= from module.prop, may differ from [dirId]. */
    val propId: String,
    val name: String,
    val disabled: Boolean,
    val remove: Boolean,
    val skipMount: Boolean,
    val isMetamodule: Boolean,
    val hasZygiskd: Boolean,
    /** Overlay file paths relative to the module root, e.g. "system/etc/hosts". */
    val overlayFiles: List<String>,
    val postFsDataScript: String?,
    val serviceScript: String?,
) {
    /** Mounted at boot: not disabled and not pending removal. */
    val enabled: Boolean get() = !disabled && !remove

    val displayName: String get() = name.ifBlank { dirId }
}

data class ModuleConflict(
    val type: ConflictType,
    val severity: ConflictSeverity,
    /** Display names of the modules involved (empty for global findings). */
    val modules: List<String>,
    /** Sample of conflicting overlay paths (OVERLAPPING_FILES only). */
    val samplePaths: List<String> = emptyList(),
    /** Total conflicting paths when [samplePaths] is truncated. */
    val pathCount: Int = 0,
)

data class ConflictReport(
    val conflicts: List<ModuleConflict>,
    val moduleCount: Int,
    /** Effective mount mode token: overlayfs, magic or metamodule. */
    val mountMode: String,
)

object ConflictDetector {

    private val KNOWN_MODES = setOf("overlayfs", "magic", "metamodule")

    private val ZYGISK_IMPL_REGEX = Regex("(?i)(zygisksu|rezygisk|zygisk[_-]?next|zygiskd|zygisk[_-]?impl)")

    // A mount invocation: optional busybox prefix, mount/bind helper name,
    // then an argument (flag, path, variable or quote). Requiring the
    // argument keeps function definitions like `bind_mount() {` out.
    private val MOUNT_CMD_REGEX = Regex("""(^|[\s;&|(`])(busybox\s+)?(mount|bind_mount|mount_bind)\s+(-|\$|/|")""")

    private val SLEEP_REGEX = Regex("""\bsleep\s+(\d+)""")

    private val LOOP_REGEX = Regex("""(?m)^\s*(while\s+(true|:|\[|test)|until\s+)""")

    /**
     * Effective mount mode exactly as ksud resolves it: the explicit
     * /data/adb/ksu/mount_mode file wins; without it a present
     * metamodule means metamodule mode; otherwise overlayfs.
     */
    fun effectiveMountMode(configuredMode: String?, metamodulePresent: Boolean): String {
        val configured = configuredMode?.trim()?.lowercase()
        if (configured in KNOWN_MODES) return configured!!
        return if (metamodulePresent) "metamodule" else "overlayfs"
    }

    fun detect(
        modules: List<ModuleSnapshot>,
        configuredMode: String?,
        metamodulePresent: Boolean,
        // AmbaSU29: the built-in bootloop protector counts as a protector.
        builtInProtectorEnabled: Boolean = false,
    ): ConflictReport {
        val mode = effectiveMountMode(configuredMode, metamodulePresent)
        val conflicts = mutableListOf<ModuleConflict>()
        val enabled = modules.filter { it.enabled }

        // 1. Multiple metamodules: only one can own mounting.
        val metamodules = modules.filter { it.isMetamodule }
        val enabledMetas = metamodules.filter { it.enabled }
        if (enabledMetas.size >= 2) {
            conflicts += ModuleConflict(
                ConflictType.MULTIPLE_METAMODULES, ConflictSeverity.ERROR,
                enabledMetas.map { it.displayName },
            )
        } else if (metamodules.size >= 2) {
            conflicts += ModuleConflict(
                ConflictType.MULTIPLE_METAMODULES, ConflictSeverity.INFO,
                metamodules.map { it.displayName },
            )
        }

        // 2. Overlapping overlay paths between enabled modules. Group
        // paths by the set of modules claiming them so one pair of
        // modules fighting over 200 files is one finding, not 200.
        val pathOwners = mutableMapOf<String, MutableList<ModuleSnapshot>>()
        for (m in enabled) {
            for (path in m.overlayFiles) {
                pathOwners.getOrPut(path) { mutableListOf() }.add(m)
            }
        }
        val byOwnerSet = mutableMapOf<List<String>, MutableList<String>>()
        for ((path, owners) in pathOwners) {
            if (owners.size >= 2) {
                val key = owners.map { it.displayName }.sorted()
                byOwnerSet.getOrPut(key) { mutableListOf() }.add(path)
            }
        }
        for ((owners, paths) in byOwnerSet) {
            conflicts += ModuleConflict(
                ConflictType.OVERLAPPING_FILES, ConflictSeverity.WARNING,
                owners,
                samplePaths = paths.sorted().take(5),
                pathCount = paths.size,
            )
        }

        // 3. skip_mount module that mounts things itself. In
        // post-fs-data this runs before the engine and before Android
        // starts, so a stall or failure there loops the splash screen.
        for (m in enabled) {
            if (!m.skipMount) continue
            if (scriptRunsMount(m.postFsDataScript)) {
                conflicts += ModuleConflict(
                    ConflictType.SELF_MOUNT_POSTFSDATA, ConflictSeverity.ERROR,
                    listOf(m.displayName),
                )
            } else if (scriptRunsMount(m.serviceScript)) {
                conflicts += ModuleConflict(
                    ConflictType.SELF_MOUNT_SERVICE, ConflictSeverity.WARNING,
                    listOf(m.displayName),
                )
            }
        }

        // 4. Multiple Zygisk implementations enabled at once.
        val zygiskImpls = enabled.filter { isZygiskImpl(it) }
        if (zygiskImpls.size >= 2) {
            conflicts += ModuleConflict(
                ConflictType.MULTIPLE_ZYGISK, ConflictSeverity.ERROR,
                zygiskImpls.map { it.displayName },
            )
        }

        // 5. Overlay content that can never mount: metamodule mode but
        // no enabled metamodule to do the mounting.
        val metaCanMount = enabledMetas.isNotEmpty()
        if (mode == "metamodule" && !metaCanMount) {
            for (m in enabled) {
                if (m.overlayFiles.isNotEmpty()) {
                    conflicts += ModuleConflict(
                        ConflictType.OVERLAY_NEVER_MOUNTS, ConflictSeverity.WARNING,
                        listOf(m.displayName),
                    )
                }
            }
        }

        // 6. OverlayFS without a bootloop protector: a bad module can
        // loop the splash screen with nothing to auto-disable it.
        if (mode == "overlayfs" && !builtInProtectorEnabled &&
            enabled.none { isBootloopProtector(it) }
        ) {
            conflicts += ModuleConflict(
                ConflictType.OVERLAYFS_NO_PROTECTOR, ConflictSeverity.WARNING,
                emptyList(),
            )
        }

        // 7. Pending removals and id problems.
        for (m in modules) {
            if (m.remove) {
                conflicts += ModuleConflict(
                    ConflictType.REMOVE_PENDING, ConflictSeverity.INFO,
                    listOf(m.displayName),
                )
            }
            if (m.propId.isNotBlank() && m.propId != m.dirId) {
                conflicts += ModuleConflict(
                    ConflictType.ID_MISMATCH, ConflictSeverity.WARNING,
                    listOf(m.displayName),
                )
            }
        }
        val duplicateIds = modules
            .filter { it.propId.isNotBlank() }
            .groupBy { it.propId }
            .filterValues { it.size >= 2 }
        for ((_, dupes) in duplicateIds) {
            conflicts += ModuleConflict(
                ConflictType.DUPLICATE_ID, ConflictSeverity.ERROR,
                dupes.map { it.displayName },
            )
        }

        // 8. Blocking waits in post-fs-data.sh. post-fs-data runs
        // before Android starts; waiting for boot_completed there can
        // never succeed and stalls the splash screen.
        for (m in enabled) {
            val script = m.postFsDataScript ?: continue
            val code = stripCommentLines(script)
            when {
                code.contains("sys.boot_completed") -> conflicts += ModuleConflict(
                    ConflictType.BLOCKING_POSTFSDATA, ConflictSeverity.ERROR,
                    listOf(m.displayName),
                )
                SLEEP_REGEX.findAll(code).any { (it.groupValues[1].toIntOrNull() ?: 0) >= 10 } ->
                    conflicts += ModuleConflict(
                        ConflictType.BLOCKING_POSTFSDATA, ConflictSeverity.WARNING,
                        listOf(m.displayName),
                    )
                LOOP_REGEX.containsMatchIn(code) && code.contains("sleep") ->
                    conflicts += ModuleConflict(
                        ConflictType.BLOCKING_POSTFSDATA, ConflictSeverity.WARNING,
                        listOf(m.displayName),
                    )
            }
        }

        val sorted = conflicts.sortedWith(
            compareBy<ModuleConflict> { it.severity.ordinal }
                .thenBy { it.type.ordinal }
                .thenBy { it.modules.firstOrNull() ?: "" }
        )
        return ConflictReport(sorted, modules.size, mode)
    }

    fun isZygiskImpl(m: ModuleSnapshot): Boolean =
        m.hasZygiskd || ZYGISK_IMPL_REGEX.containsMatchIn(m.dirId) ||
            ZYGISK_IMPL_REGEX.containsMatchIn(m.name)

    fun isBootloopProtector(m: ModuleSnapshot): Boolean =
        m.dirId.contains("bootloop", ignoreCase = true) ||
            m.name.contains("bootloop", ignoreCase = true)

    fun scriptRunsMount(script: String?): Boolean {
        if (script.isNullOrBlank()) return false
        return stripCommentLines(script).lineSequence().any { line ->
            val trimmed = line.trimStart()
            // echo/printf lines mentioning mount are messages, not mounts.
            if (trimmed.startsWith("echo ") || trimmed.startsWith("printf ")) return@any false
            MOUNT_CMD_REGEX.containsMatchIn(line)
        }
    }

    private fun stripCommentLines(script: String): String =
        script.lineSequence()
            .filterNot { it.trimStart().startsWith("#") }
            .joinToString("\n")

    // -----------------------------------------------------------------
    // Collector output parsing. The collector shell script prints
    // marker-delimited sections; parsing lives here so the fixture
    // harness can exercise it off-device with canned output.
    // -----------------------------------------------------------------

    const val MARK_MODE = "@@AMBA_MODE@@"
    const val MARK_PROTECTOR = "@@AMBA_PROTECTOR@@"
    const val MARK_METALINK = "@@AMBA_METALINK@@"
    const val MARK_MODULE = "@@AMBA_MODULE@@"
    const val MARK_PROP = "@@AMBA_PROP@@"
    const val MARK_FILES = "@@AMBA_FILES@@"
    const val MARK_POSTFSDATA = "@@AMBA_POSTFSDATA@@"
    const val MARK_SERVICE = "@@AMBA_SERVICE@@"
    const val MARK_END = "@@AMBA_END@@"

    data class CollectedModules(
        val modules: List<ModuleSnapshot>,
        val configuredMode: String?,
        val metamodulePresent: Boolean,
        val builtInProtectorEnabled: Boolean = true,
    )

    fun parseCollectorOutput(output: String): CollectedModules {
        var configuredMode: String? = null
        var metalinkTarget: String? = null
        // Built-in protector defaults on in ksud; only an explicit
        // enabled=0 in its config turns it off.
        var builtInProtectorEnabled = true
        val modules = mutableListOf<ModuleSnapshot>()

        var section = ""
        var dirId = ""
        var flags = mutableSetOf<String>()
        var zygiskd = false
        var prop = StringBuilder()
        var files = mutableListOf<String>()
        var postFsData: StringBuilder? = null
        var service: StringBuilder? = null

        fun flushModule() {
            if (dirId.isEmpty()) return
            val props = parseModuleProp(prop.toString())
            val metaValue = props["metamodule"]?.trim()
            modules += ModuleSnapshot(
                dirId = dirId,
                propId = props["id"]?.trim().orEmpty(),
                name = props["name"]?.trim().orEmpty(),
                disabled = "disable" in flags,
                remove = "remove" in flags,
                skipMount = "skip_mount" in flags,
                isMetamodule = metaValue == "1" || metaValue.equals("true", ignoreCase = true),
                hasZygiskd = zygiskd,
                overlayFiles = files.toList(),
                postFsDataScript = postFsData?.toString()?.takeIf { it.isNotBlank() },
                serviceScript = service?.toString()?.takeIf { it.isNotBlank() },
            )
        }

        for (rawLine in output.lineSequence()) {
            val line = rawLine.trimEnd('\r')
            when {
                line == MARK_MODE -> section = "mode"
                line == MARK_PROTECTOR -> section = "protector"
                line == MARK_METALINK -> section = "metalink"
                line.startsWith(MARK_MODULE) -> {
                    flushModule()
                    dirId = line.removePrefix(MARK_MODULE).trim()
                    flags = mutableSetOf()
                    zygiskd = false
                    prop = StringBuilder()
                    files = mutableListOf()
                    postFsData = null
                    service = null
                    section = "flags"
                }
                line == MARK_PROP -> section = "prop"
                line == MARK_FILES -> section = "files"
                line == MARK_POSTFSDATA -> {
                    section = "postfsdata"
                    postFsData = StringBuilder()
                }
                line == MARK_SERVICE -> {
                    section = "service"
                    service = StringBuilder()
                }
                line == MARK_END -> {
                    flushModule()
                    dirId = ""
                    section = ""
                }
                else -> when (section) {
                    "mode" -> if (configuredMode == null && line.isNotBlank()) {
                        configuredMode = line.trim()
                    }
                    "metalink" -> if (metalinkTarget == null && line.isNotBlank()) {
                        metalinkTarget = line.trim()
                    }
                    "protector" -> {
                        val trimmed = line.trim()
                        if (trimmed.startsWith("enabled=")) {
                            builtInProtectorEnabled =
                                trimmed.removePrefix("enabled=").trim() !in
                                setOf("0", "false", "no", "off")
                        }
                    }
                    "flags" -> when {
                        line.startsWith("flag:") -> flags += line.removePrefix("flag:").trim()
                        line.startsWith("zygiskd:") -> zygiskd = true
                    }
                    "prop" -> prop.appendLine(line)
                    "files" -> {
                        val path = line.trim()
                        if (path.isNotEmpty()) {
                            val prefix = "/data/adb/modules/$dirId/"
                            files += if (path.startsWith(prefix)) path.removePrefix(prefix) else path
                        }
                    }
                    "postfsdata" -> postFsData?.appendLine(line)
                    "service" -> service?.appendLine(line)
                }
            }
        }
        flushModule()

        val metalinkId = metalinkTarget
            ?.removeSuffix("/")
            ?.substringAfterLast("/")
            ?.takeIf { it.isNotBlank() }
        val metamodulePresent = modules.any { it.isMetamodule } ||
            (metalinkId != null && modules.any { it.dirId == metalinkId })
        return CollectedModules(
            modules, configuredMode, metamodulePresent, builtInProtectorEnabled
        )
    }

    fun parseModuleProp(text: String): Map<String, String> {
        val props = mutableMapOf<String, String>()
        for (line in text.lineSequence()) {
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue
            val eq = trimmed.indexOf('=')
            if (eq > 0) {
                props[trimmed.substring(0, eq).trim()] = trimmed.substring(eq + 1)
            }
        }
        return props
    }
}
