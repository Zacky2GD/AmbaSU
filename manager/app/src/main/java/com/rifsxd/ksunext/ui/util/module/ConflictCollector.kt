package com.rifsxd.ksunext.ui.util.module

import com.rifsxd.ksunext.ui.util.createRootShell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * AmbaSU22: gathers module state for [ConflictDetector] through one
 * root-shell pass over /data/adb/modules, the same way the rest of
 * the manager reads module info (KsuCli root shell). Read-only: the
 * script only cats module.prop / stage scripts and lists overlay
 * files; it never writes to the modules directory.
 */
object ConflictCollector {

    private val COLLECT_SCRIPT = """
        echo ${ConflictDetector.MARK_MODE}
        cat /data/adb/ksu/mount_mode 2>/dev/null
        echo ${ConflictDetector.MARK_PROTECTOR}
        cat /data/adb/ksu/boot_protector.conf 2>/dev/null
        echo ${ConflictDetector.MARK_METALINK}
        readlink /data/adb/metamodule 2>/dev/null
        for d in /data/adb/modules/*/; do
          [ -d "${'$'}d" ] || continue
          echo "${ConflictDetector.MARK_MODULE} ${'$'}(basename "${'$'}d")"
          [ -f "${'$'}{d}disable" ] && echo flag:disable
          [ -f "${'$'}{d}remove" ] && echo flag:remove
          [ -f "${'$'}{d}skip_mount" ] && echo flag:skip_mount
          [ -f "${'$'}{d}update" ] && echo flag:update
          [ -e "${'$'}{d}bin/zygiskd" ] && echo zygiskd:1
          [ -e "${'$'}{d}bin/zygiskd64" ] && echo zygiskd:1
          echo ${ConflictDetector.MARK_PROP}
          cat "${'$'}{d}module.prop" 2>/dev/null
          echo ${ConflictDetector.MARK_FILES}
          for p in system vendor product system_ext odm oem; do
            [ -d "${'$'}{d}${'$'}p" ] && find "${'$'}{d}${'$'}p" \( -type f -o -type l \) 2>/dev/null | head -n 3000
          done
          echo ${ConflictDetector.MARK_POSTFSDATA}
          head -c 65536 "${'$'}{d}post-fs-data.sh" 2>/dev/null
          echo ${ConflictDetector.MARK_SERVICE}
          head -c 65536 "${'$'}{d}service.sh" 2>/dev/null
          echo ${ConflictDetector.MARK_END}
        done
    """.trimIndent()

    /** Returns null when the root shell produced no usable output. */
    suspend fun collect(): ConflictDetector.CollectedModules? = withContext(Dispatchers.IO) {
        runCatching {
            val shell = createRootShell(true)
            val result = shell.newJob()
                .add(COLLECT_SCRIPT)
                .to(ArrayList<String>(), null)
                .exec()
            if (!result.isSuccess && result.out.isEmpty()) return@runCatching null
            ConflictDetector.parseCollectorOutput(result.out.joinToString("\n"))
        }.getOrNull()
    }

    suspend fun runDetection(): ConflictReport? {
        val collected = collect() ?: return null
        return ConflictDetector.detect(
            collected.modules,
            collected.configuredMode,
            collected.metamodulePresent,
            collected.builtInProtectorEnabled,
        )
    }
}
